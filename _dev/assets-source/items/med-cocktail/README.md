# Медкоктейль — модель, материалы и иконка

Реалистичная полевая модель шприца для `examplemod:med_cocktail` (а также общая геометрия для `mutagen_protection` и `mutagen_mobility`, которые в игре используют анимацию `MedCocktailVisual`).

## Исходники и экспорт

- `mesh_lib.py` — генератор цилиндрических/токарных/призматических сеток с запеканием AO и износа в вершинные цвета (`vc`).
- `textures.py` — процедурные материалы (`shell`, `metal`, `rubber`, `fluid`, `details` с бумажной этикеткой и мерной шкалой).
- `build.py` — сборка 4 частей (`body`, `plunger`, `dose`, `full`) с сохранением координат иглы (`x = 0.1`), упора (`x = 16.0`) и хода поршня (`2.5` модельных единицы от `x = 8.2` до `5.7`).
- `render_preview.py` — генерация 128×128 GUI-иконки `med_cocktail_icon.png` и студийных превью.
- `validate.py` — структурная проверка OBJ/MTL/JSON/PNG и установка в ресурсы мода (`--install`).

```powershell
py -3 _dev/assets-source/items/med-cocktail/build.py
py -3 _dev/assets-source/items/med-cocktail/render_preview.py
py -3 _dev/assets-source/items/med-cocktail/validate.py --install
```
