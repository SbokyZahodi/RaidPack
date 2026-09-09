# 05 — Project Y Content

Содержимое мода контента Project Y.

В `assets/projecty_mutants` находятся импортированные модели, анимации,
текстуры и звуки 10 мутантов; поведение принадлежит модулю `02-project-y-ai`.

В модуль перенесены 28 нагрудников из `OFTLegacy-0.350-dev`. Исходные OBJ/MTL
сохранены в `src/main/resources/assets/examplemod/models/armor`, текстуры — в
`textures/models/armor`, иконки — в `textures/items/armor`.

Каждый комплект регистрируется как предмет `examplemod:legacy_armor_<id>` и
доступен во вкладке `OFT Legacy Armor`. Например:

`/give @p examplemod:legacy_armor_abo`

Предполагаемые границы: предметы, лут-таблицы, торговцы, фракции, репутация, задания, точки интереса и локализация.
