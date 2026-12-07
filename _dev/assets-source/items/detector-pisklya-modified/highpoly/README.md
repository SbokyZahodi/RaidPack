# П-01М: высокополигональный исходник

Генератор модифицированной «Пискли»: серый корпус, пассивный блок на правом
боку, короткая антенна и новая маркировка. Модель подготовлена отдельно;
runtime-ассеты и Java-интеграция в текущую сборку не подключены.

## Сборка

```powershell
py -3 _dev/assets-source/items/detector-pisklya-modified/highpoly/build.py
py -3 _dev/assets-source/items/detector-pisklya-modified/highpoly/render_preview.py
py -3 _dev/assets-source/items/detector-pisklya-modified/highpoly/validate.py
py -3 _dev/assets-source/items/detector-pisklya-modified/highpoly/verify_runtime.py
```

`build.py` пишет `out/detector_pisklya_m_hi.obj`, `.mtl`, `.json`,
контактный `_contact`-вариант и текстуры. `render_preview.py` читает готовый
экспорт и собирает листы в `preview/` без запуска игры.

## Состав

- 52 762 треугольника, 27 300 граней.
- 9 материалов, собственные текстуры Project Y.
- Серый корпус: вершинные цвета `shell`/`shell_dark` в `mesh_lib.color_for`.
- Пассивный блок: `build.py`, секция `modified: bolt-on passive scanner module`.
- Новая маркировка: `stencil`, `service_label`, `serial`, `mod_badge` и
  `mod_label` в `textures.py`.

## Предпросмотр

- `preview/detector-pisklya-m-hi-preview.png`
- `preview/detector-pisklya-m-hi-detail.png`
- `preview/detector-pisklya-m-hi-compare.png`

Перед интеграцией проверить геометрию, UV, материалы и читаемость в
инвентаре; игровая приёмка остаётся за пользователем.
