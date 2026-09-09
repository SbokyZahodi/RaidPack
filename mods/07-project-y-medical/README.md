# 07 — Project Y Medical

Базовая полевая медицина: три аптечки и бинт.

- `medical/MedicalBalance.java` — чистые числовые константы баланса (HP и длительность применения), без зависимостей от Minecraft; покрыты тестом `MedicalBalanceTest`.
- `medical/MedicalContent.java` — регистрация предметов `examplemod:medkit`, `examplemod:army_medkit`, `examplemod:sci_medkit` и `examplemod:bandage` через общий `ExampleMod.ITEMS`.
- `medical/MedicalItem.java` — общий базовый класс: зажатие ПКМ (`startUsingItem`), ванильный `UseAnim` для вида от первого лица, серверное лечение в `finishUsingItem`, мягкое прерывание (отмена только отпусканием кнопки или сменой предмета).
- Аптечки (`medkit` полевая, `army_medkit` армейская, `sci_medkit` научная) разделяют animationKey `medkit`: анимация применения (первое лицо `MedicalFirstPersonAnimator`, third-person `MedicalPlayerAnimator`) у всех трёх одинаковая, как у полевой.
- `medical/client/MedicalHud.java` — индикатор применения (Modern UI): панель с названием и полосой прогресса, читает ванильные `getUseItem()` / `getUseItemRemainingTicks()`, сетевой пакет не нужен.
- `medical/client/MedicalClientSetup.java` — клиентская инициализация; при наличии мода `playeranimator` через рефлексию подключает `medical/compat/MedicalPlayerAnimator.java`.
- `medical/compat/MedicalPlayerAnimator.java` — third-person поза лечения поверх слоёв TaCZ (приоритет ниже оружейных), кодовая `KeyframeAnimation` (наклон корпуса и рук), изоляция: класс грузится только при `ModList.isLoaded("playeranimator")`.

Эффекты на первом этапе — только восстановление HP. Инфекции (`infection/PlayerInfections`) не затрагиваются.
