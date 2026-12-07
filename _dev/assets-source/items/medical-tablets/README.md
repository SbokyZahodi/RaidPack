# Medical Tablets & Loose Pills (`medical-tablets`)

Процедурный генератор высокодетализированных моделей блистеров и отдельных таблеток/капсул:

- `caffeine_tablets` — кофеин-бензоат (бежево-кремовые плоские таблетки с риской, жёлто-золотая маркировка)
- `antirad_tablets` — антирад-цистамин (жёлтые выпуклые таблетки в оболочке, кирпично-красная маркировка)
- `bio_sorbent_tablets` — биосорбент (тёмно-серые плоские таблетки с риской, зелёная маркировка)
- `psi_blocker_tablets` — пси-блокатор (красно-бордовые двухсоставные капсулы, багровая маркировка)
- `medkit_pill` + `<id>_pill` — отдельные таблетки/капсулы для анимации приёма от первого и третьего лица

Для каждого блистера формируются 4 анимируемые детали (`*_blister_body`, `*_blister_cell`, `*_blister_body_left`, `*_blister_cell_left`), полная сборка `*_blister_full` и иконка `128×128`.

## Сборка и установка

Из корня проекта:

```powershell
py -3 _dev/assets-source/items/medical-tablets/build.py
py -3 _dev/assets-source/items/medical-tablets/render_preview.py
py -3 _dev/assets-source/items/medical-tablets/validate.py --install
```
