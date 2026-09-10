# Project Y — каталог модов

Этот файл фиксирует назначение модов в рабочем Prism instance. Jar-файлы
физически остаются во внешнем instance; проектный resource pack поставляется
вместе с репозиторием в `_dev/modpack/overrides/resourcepacks/`.

| Mod | Версия | Роль | Статус |
|---|---:|---|---|
| Project Y Core / `examplemod` | `1.0.1` | базовая игровая логика, Modern UI-инвентарь, редактор зон и интеграция JourneyMap | required |
| TaCZ | `1.1.8-hotfix` | оружие и баллистическая база | required |
| TACZ: NPCs / `tacznpcs` | `2.1.0` | вооружённые NPC с шаблонами экипировки; рейдовый отряд Project Y | required, client & server |
| Ragdollified / `ragdollified` | `1.0.3-RELEASE` | физические регдоллы смерти NPC; Project Y оставляет лут в отдельном рюкзаке и исключает собственных мутантов через `ragdollified-common.toml` | required, client; server optional; Minecraft 1.20.1, Forge 47.4.0+ |
| First-person Model | `2.7.2-mc1.20.1` | отображение тела и рук в первом лице, анимации движения | installed, client |
| Not Enough Animations | `1.12.4-mc1.20.1` | анимационный слой для First-person Model | installed, client dependency |
| TaCZ First Person Compat | `3.0.0` | адаптация First-person Model к моделям оружия TaCZ | installed, client adapter |
| playerAnimator | `1.0.2-rc1+1.20-forge` | опциональная библиотека анимаций, доступная для TaCZ | installed, optional |
| Entity Model Features (EMF) | `3.3.2-forge-1.20.1` | движок моделей и анимаций для Fresh Moves | installed, client dependency |
| Entity Texture Features (ETF) | `7.2.1-forge-1.20.1` | обязательная зависимость EMF/Fresh Moves | installed, client dependency |
| Fresh Moves | `v3.1`, no animated eyes | ресурс-пак с изменёнными idle, ходьбой, бегом и плаванием | installed, not enabled |
| Modern UI | `1.20.1-3.12.0.1` | клиентский UI framework, сглаженный текст и эффекты интерфейса | installed, UI enhancement |
| Zcraft Decoration | `1.0.1` (внутри JAR: `1.0.0`) | постапокалиптический декор базы: военные ящики, бочки, техника и промышленный хлам | installed, client & server; русский перевод (`assets/zcraft_decorations/lang/ru_ru.json`, все 921 ключи) поставляет Project Y Core |
| JourneyMap | `1.20.1-6.0.4-forge` | полноэкранная карта и слой зон Project Y через API v2 | installed, integration ready |
| WorldEdit | `7.2.15` | выделение областей и редактирование мира; источник выделения для `/ai` | installed, Forge 1.20.1, client & server |
| WorldEdit CUI | `1.20+01` | клиентская визуализация границ выделения WorldEdit | installed, Forge 1.20.1, client only |
| FramedBlocks | `9.4.3` | аналог Carpenter's Blocks для карты `STALCRAFT-Zone-1.20.1`: framed-склоны с камуфляжем любого блока, куда мигрируют все бывшие carpenter-склоны | installed, Forge 1.20.1, client & server; конверсия выполняется офлайн-скриптами `_dev/tools/map-adapt/` |
| EntityCulling | `1.10.5-mc1.20.1` | клиентская оптимизация: не рендерит сущности вне прямой видимости | installed, client |
| Embeddium | `0.3.31+mc1.20.1` | клиентская оптимизация рендера | optional |
| Oculus | `1.8.0` | shader pipeline для визуала Зоны | optional |

## Ресурс-паки

| Ресурс-пак | Версия | Статус |
|---|---:|---|
| `STALKER_X256_PACK_1.20.1_Adapted.zip` | адаптация `Stalker_x256_pack_1.5.2-1.8` под Minecraft `1.20.1` | установлен и включён |
| Fresh Moves | `v3.1`, no animated eyes | установлен, не включён |

При добавлении мода обновляй эту таблицу, проверяй совместимость с Minecraft `1.20.1`/Forge и указывай, нужен ли ему отдельный адаптер в `mods/01-project-y-core/src/main/java/.../compat/`.
