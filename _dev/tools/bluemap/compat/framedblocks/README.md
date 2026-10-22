# FramedBlocks в BlueMap

Нативный адаптер для зафиксированных BlueMap CLI 5.29 и FramedBlocks 9.4.3.
Работает в отдельной Java BlueMap; в игровой instance ничего не устанавливает.
Мир только читается через стандартный MCA-загрузчик BlueMap.

Поддерживает `framed_collapsible_block` (все шесть направлений деформации,
четыре 5-битных смещения, выбор диагонали `rot_split_line`) и вертикальные
`framed_slope`, `framed_corner_slope`, `framed_inner_corner_slope` с `yslope=true`.
Также поддерживает `framed_post` по трём осям: профиль 4/16 блока с
камуфляжем, в том числе тонкий ствол разбитого танка у военного склада.
Материал берётся из `camo.state`, включая его свойства, направленные текстуры,
ресурс-паки, прозрачность и окраску по биому. Соседний каркас не считается
полным кубом при удалении граней.

Не заявлена поддержка всех форм из библиотеки FramedBlocks. Другие формы,
горизонтальные скосы, reinforced и нестандартные типы камуфляжа используют
исходную модель BlueMap. Sloped Stairs и Fence пока остаются штатными моделями.
Для материала ожидается обычная кубическая модель; процедурные клиентские
модели и соединённые текстуры Minecraft не воспроизводятся.

Сборка и неигровые тесты: `../../build-framedblocks.ps1`. Она также вызывается
из `setup-bluemap.ps1`. Компилятор Eclipse JDT 3.46.0 скачивается с Maven Central
и проверяется по SHA-256. Полученный JAR устанавливается только в
`.local/config/packs/90-project-y-framedblocks.jar`.

Первый рендер с адаптером выполнен заново для одного Агропрома. Прежний рендер
сохранён для отката в `.local/web/maps/smooth_agroprom-before-framedblocks`.
Повторная обработка существующего атласа: остановить сервис и запустить
`bluemap.ps1 -Action Start -ForceRender`. При изменении набора ресурсов старые
тайлы и новый атлас смешивать нельзя; старый каталог карты сначала сохраняют
под отдельным именем, затем строят новый.

`node ../../verify-framedblocks.mjs` сравнивает тайл возле координат скриншота
(-5178, 2268): исчезновение каркасной текстуры, появление травы и дробных высот.
Это проверка файлов рендера; визуальное соответствие проверяет пользователь.

Исходные контракты и формат данных:

- [BlueMap native addons](https://github.com/BlueMap-Minecraft/AddonTemplate)
- [BlueMap 5.29 renderer](https://github.com/BlueMap-Minecraft/BlueMap/tree/v5.29/core/src/main/java/de/bluecolored/bluemap/core/map/hires)
- [FramedBlocks 1.20 geometry and saved offsets](https://github.com/XFactHD/FramedBlocks/tree/1.20/src/main/java/xfacthd/framedblocks)

Адаптер использует внутренние классы BlueMap, поэтому при обновлении BlueMap
нужно пересобрать и проверить совместимость. Чужие классы в JAR не включаются.
