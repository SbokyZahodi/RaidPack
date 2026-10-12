# 07 — Project Y Medical

Базовая полевая медицина: три аптечки и бинт.

- `medical/MedicalBalance.java` — чистые числовые константы баланса (HP и длительность применения), без зависимостей от Minecraft; покрыты тестом `MedicalBalanceTest`.
- `medical/MedicalContent.java` — регистрация предметов `examplemod:medkit`, `examplemod:army_medkit`, `examplemod:sci_medkit` и `examplemod:bandage` через общий `ExampleMod.ITEMS`.
- `medical/MedicalItem.java` — общий базовый класс: зажатие ПКМ (`startUsingItem`), ванильный `UseAnim` для вида от первого лица, серверное лечение в `finishUsingItem`, мягкое прерывание (отмена только отпусканием кнопки или сменой предмета).
- После полного применения любого медицинского предмета действует кулдаун 1 секунду перед следующим применением того же типа, в том числе из другого стака или руки. Общий обработчик `item/ConsumableCooldowns.java` в core применяет такую же паузу к еде и напиткам; прерванное применение кулдаун не запускает.
- Аптечки (`medkit` полевая, `army_medkit` армейская, `sci_medkit` научная) разделяют animationKey `medkit`: анимация применения (первое лицо `MedicalFirstPersonAnimator`, third-person `MedicalPlayerAnimator`) у всех трёх одинаковая, как у полевой.
- `medical/MedkitUseSequence.java` — этапы применения: поднять футляр, открыть крышку, достать перевязочный пакет, дважды прижать его к запястью, закрыть и убрать аптечку. Этапы растягиваются на текущую длительность каждой аптечки (4 / 5 / 6 секунд); звуки открытия, извлечения, прижатия и закрытия привязаны к прогрессу.
- `medical/client/MedkitVisual.java` и `models/item/medical/` — полые футляры с припасами, отдельные крышки на шарнире и перевязочный пакет; используются исходные текстуры трёх аптечек. В первом лице участвуют обе руки, вторую занятую руку временно скрывает анимация; поддерживаются основная/вторая рука и левша. Отмена плавно возвращает предмет; third-person поза выполняет одну последовательность без зацикливания и начинает с текущего прогресса при смене камеры.
- `medical/client/MedicalHud.java` — индикатор применения (Modern UI): панель с названием и полосой прогресса, читает ванильные `getUseItem()` / `getUseItemRemainingTicks()`, сетевой пакет не нужен.
- `medical/client/MedicalClientSetup.java` — клиентская инициализация; при наличии мода `playeranimator` через рефлексию подключает `medical/compat/MedicalPlayerAnimator.java`.
- `medical/compat/MedicalPlayerAnimator.java` — third-person поза лечения поверх слоёв TaCZ (приоритет ниже оружейных), кодовая `KeyframeAnimation` (наклон корпуса и рук), изоляция: класс грузится только при `ModList.isLoaded("playeranimator")`.

Эффекты на первом этапе — только восстановление HP. Инфекции (`infection/PlayerInfections`) не затрагиваются.
