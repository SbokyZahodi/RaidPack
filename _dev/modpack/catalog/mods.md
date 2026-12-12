# Project Y — каталог модов

Этот файл фиксирует назначение модов в рабочем Prism instance. Jar-файлы
физически остаются во внешнем instance; проектный resource pack поставляется
вместе с репозиторием в `_dev/modpack/overrides/resourcepacks/`.

| Mod | Версия | Роль | Статус |
|---|---:|---|---|
| Project Y Core / `raidpack` | `1.0.1` | базовая игровая логика, Modern UI-инвентарь, редактор зон и интеграция JourneyMap | required |
| TaCZ | `1.1.8-hotfix` | оружие и баллистическая база | required |
| TACZ: NPCs / `tacznpcs` | `2.1.0` | вооружённые NPC с шаблонами экипировки; рейдовый отряд Project Y | required, client & server |
| [MM] Modern Mayhem / `mm` | `1.20.1-2.0.0` | современная военная экипировка, ПНВ/NVG, COTI и анимации; полная совместимость с TaCZ | installed, client & server; requires Curios API and GeckoLib |
| Curios API / `curios` | `5.14.1+1.20.1` | слоты экипировки для ПНВ Modern Mayhem | installed, dependency |
| GeckoLib / `geckolib` | `4.8.4` | библиотека анимаций Modern Mayhem | installed, dependency |
| Ragdollified / `ragdollified` | `1.1.1-hotfix-RELEASE` | регдолл игрока с камерой смерти, следующей за головой тела; физические регдоллы прочих мобов; `tacznpcs:npc` и собственные мутанты исключены, потому что Project Y создаёт свои лутаемые тела; 1.1.1-hotfix не роняет воркер физики при исчерпании бюджета тел Jolt (32768) — в 1.0.3 `ran out of bodies` отключал регдоллы до перезагрузки мира | installed, client & server; required for player ragdoll/death camera, optional for Project Y NPC corpses; Minecraft 1.20.1, Forge 47.4.0+ |
| First-person Model | `2.7.2-mc1.20.1` | отображение тела и рук в первом лице, анимации движения | installed, client |
| Not Enough Animations | `1.12.4-mc1.20.1` | анимационный слой для First-person Model | installed, client dependency |
| TaCZ First Person Compat | сторонний jar не нужен | адаптация First-person Model к моделям оружия TaCZ; сторонний jar `tacz-firstperson-compat-forge-1.20.1-1.1.4.jar` не установлен — его миксины не проходили загрузку (`missing an @Mixin annotation`). Мост Project Y Core (`compat/firstperson`) через публичный `LogicHandler.addAutoVanillaHandsItem` сохраняет тело и ноги FPM, отдаёт рендер оружия и рук TaCZ и подавляет дублирующиеся руки/оружие тела, включая dynamic hands при взгляде вниз. Предметы оружия восстанавливаются в списке каждый клиентский тик после перезагрузки настроек FPM; тело не отключается через `ActivationHandler` или auto-disable. Слои позы тела TaCZ (`lower`, `loop_upper`, `once_upper`, `rotation`) маскируются только в проходе FPM через модификатор PlayerAnimator: тело и ноги остаются в обычной позе, боковые руки скрываются. Анимации самого оружия и вид от третьего лица сохраняются | replaced by Project Y Core bridge |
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
| Embeddium | `0.3.31+mc1.20.1` | клиентская оптимизация рендера | installed, client; required for atmosphere profile |
| ModernFix / `modernfix` | `5.27.85+mc1.20.1` | оптимизация внутренних механизмов Minecraft/Forge, загрузки ресурсов и расхода памяти | installed, optional, client & server; Minecraft 1.20.1, Forge; 10 декабря 2026 в `config/modernfix-mixins.properties` включены `mixin.perf.dynamic_resources=true` и `mixin.perf.faster_item_rendering=true`; игровая совместимость требует проверки |
| FerriteCore / `ferritecore` | `6.0.1` | сокращение расхода памяти на состояния блоков и связанные структуры Minecraft | installed, optional, client & server; Minecraft 1.20.1, Forge; стандартные настройки, отдельный Java-адаптер не нужен; игровая совместимость требует проверки |
| Oculus | `1.8.0` | shader pipeline для визуала Зоны | installed, client; required for atmosphere profile |
| Distant Horizons / `distanthorizons` | `3.3.3-1.20.1` | дальний рельеф через LOD с Hysteria V7 | installed for test, optional, client; Forge 1.20.1, Oculus 1.8.0; 128 чанков, только существующие территории; адаптер первого камуфляжа FramedBlocks в `05-raidpack-content/compat/distanthorizons`; игровая совместимость требует проверки; см. [distant-horizons.json](distant-horizons.json) и [гайд](../../docs/workflow/distant-horizons.md) |
| Super Resolution / `super_resolution` | `0.9.2-alpha.2+opengl` | DLSS/FSR/XeSS-апскейлинг и интерфейс генерации кадров | removed from active mods; заменён на ForgeGGTU 13 октября 2026; JAR сохранён вне mods для отката, см. `super-resolution.json` |
| ForgeGGTU / `resolutionscaler` | `1.1.0+mc1.20.1` | генерация кадров и временной апскейлинг для Oculus | removed from active mods; пользователь сообщил, что работает плохо; заменён на FrameGen 14 октября 2026; JAR и конфиг сохранены для отката, см. `ggtu.json` |
| FrameGen / `framegen` | `1.3` | генерация кадров через перепроекцию изображения и глубины | removed; пользователь сообщил, что тоже работает плохо, и запросил удаление 14 октября 2026; см. `framegen.json` |
| AmbientSounds / `ambientsounds` | `6.3.8` | ветер, шелест листвы и погодное окружение; тихий профиль Project Y через ресурс-пак | installed, client; requires CreativeCore; no custom Java adapter |
| CreativeCore / `creativecore` | `2.12.40` | обязательная библиотека AmbientSounds (минимум `2.12.36`) | installed, dependency; no custom adapter |
| Sound Physics Remastered / `sound_physics_remastered` | `forge-1.20.1-1.5.1` (alpha) | эхо помещений и приглушение за стенами; сигналы Гейгера, уведомления и музыка исключены из обработки | installed, client; no custom Java adapter; TaCZ audio requires in-game verification |
| Camera Overhaul / `cameraoverhaul` | `2.1.2-forge` (mc 1.20–1.20.5) | тряска камеры от выстрелов TaCZ, приземлений и спринта; клиентский эффект первого лица | installed, client; requires Cloth Config API; игровая совместимость требует проверки |
| Cloth Config API / `cloth-config` | `11.1.136+forge` | библиотека конфигураций; зависимость Camera Overhaul | installed, dependency |
| TCT Flashlight / `flashlight` | `5.0` | фонарь, налобный фонарь и динамический свет; тёмные помещения Зоны | installed, client & server; requires TCT Core; игровая совместимость требует проверки |
| TCT Core / `tctcore` | `2.2` (jar помечен автором как `2.3`) | библиотека TCT Flashlight | installed, dependency |
| Falling Leaves / `fallingleaves` | `1.20.1-2.1.2` | падающая листва у деревьев; лёгкий атмосферный слой | installed, client |
| Particle Rain / `particlerain` | `v4.0.1+1.20.1-forge` | плотный дождь, капли и погодные частицы | removed from active mods; отключён по запросу пользователя 14 октября 2026; jar сохранён с суффиксом `.disabled` для отката, настройки больше не синхронизируются |
| Spark / `spark` | `1.10.53-forge` | профайлер FPS и тиков сервера для диагностики модпака | installed, diagnostics, client & server |
| ImmediatelyFast / `immediatelyfast` | `1.5.5+1.20.4-forge` | батчинг рендера сущностей, блок-сущностей и буферов OpenGL | installed, optional, client; 10 декабря 2026 заменил прежний `1.2.4+1.20.1` (оставлен как `.disabled`): `IrisCompat` поддерживает Oculus `1.8.0` (`net.irisshaders.iris.vertices.ImmediateState`); в `config/immediatelyfast.json` отключены `font_atlas_resizing`, `hud_batching` и `fast_text_lookup` для совместимости с Modern UI; игровая совместимость требует проверки |
| Radium / `radium` | `0.12.4` | Forge-порт Lithium: оптимизация игровой логики, физики, чанков и ИИ мобов | installed, optional, client & server; 10 декабря 2026 заменил `canary-mc1.20.1-0.3.3.jar` (отключён как `.disabled` во избежание конфликта двух портов Lithium); игровая совместимость требует проверки |

## Атмосферные и клиентские моды (октябрь 2026)

9 октября 2026 в `Project Y - TaCZ` установлены Camera Overhaul (с зависимостью
Cloth Config API), TCT Flashlight (с зависимостью TCT Core), Falling Leaves,
Particle Rain, Spark и ImmediatelyFast. Все jar скачаны с Modrinth CDN;
SHA-512 сверены, версии, URL и контрольные суммы зафиксированы в
[immersion.json](immersion.json) и [performance.json](performance.json).
Jar Camera Overhaul переименован при установке: в оригинальном имени
`CameraOverhaul-v2.1.2-forge+mc[1.20-1.20.5].jar` квадратные скобки ломают
скачивание через PowerShell, Forge имя jar не анализирует.

14 октября 2026 Particle Rain убран из активной сборки по запросу пользователя:
`particlerain-4.0.1+1.20.1-forge.jar` переименован в `.jar.disabled`.
Его эффекты дождя и стекающих капель отключены со следующего запуска игры;
настройки Particle Rain исключены из синхронизации атмосферного профиля.

Первый игровой запуск 9 октября 2026 15:33 упал с кодом -1: ImmediatelyFast
1.2.4 при создании окна принудительно инициализирует Iris-совместимость,
обнаружив Oculus 1.8.0, и не находит класс
`net.coderbot.iris.vertices.ImmediateState`
(`ClassNotFoundException` в `forge.net.raphimc.immediatelyfast.compat.IrisCompat.init`),
необработанное исключение выходит из конструктора `Window` и убивает клиент.
Формулировку «Found Iris/Oculus 1.8.0. Enabling compatibility.» ImmediatelyFast
выводит перед ошибкой. Toggle совместимости в конфиге нет, jar переименован в
`ImmediatelyFast-1.2.4+1.20.1.jar.disabled`. Возврат возможен после выхода
исправления ImmediatelyFast под Oculus 1.8.0 или замены Oculus.

Конфигурация оставшихся модов оставлена по умолчанию. Игровое тестирование
не выполнялось — проверьте изменения внутри игры. Перезапуск — через проектный
ярлык, мир — `STALCRAFT Zone`:

1. Проверить загрузку модпака без крашей (в первую очередь Camera Overhaul
   рядом с Modern UI и Oculus).
2. Ночь или тёмное помещение: фонарь TCT Flashlight — конус света, налобный
   фонарь, динамический свет.
3. Выстрелы TaCZ, приземления и спринт — тряска камеры Camera Overhaul.
4. Дождь — отсутствие дополнительных частиц Particle Rain и стекающих капель
   с поверхностей после перезапуска игры.
5. Деревья — падающая листва Falling Leaves.
6. Профилировка `/spark profiler start` и `stop` для замера FPS/тиков и
   поиска узких мест.

Откат при закрытой игре: переименовать в `minecraft/mods/` установленные jar
`CameraOverhaul-v2.1.2-forge-1.20.1.jar`,
`cloth-config-11.1.136-forge.jar`, `flashlight-5.0-forge-1.20.1.jar`,
`tctcore-2.3-forge-1.20.1.jar`, `fallingleaves-1.20.1-2.1.2.jar`,
`spark-1.10.53-forge.jar`, добавив к имени `.disabled`;
`particlerain-4.0.1+1.20.1-forge.jar` уже отключён по запросу пользователя,
а `ImmediatelyFast-1.2.4+1.20.1.jar` — после краша запуска.
После отката обновить статусы
в этой таблице.

## Оптимизация движка

6 октября 2026 в `Project Y - TaCZ` установлены стабильные Forge-релизы
ModernFix и FerriteCore. Версии, ссылки на релизы, URL JAR и SHA-512
зафиксированы в [performance.json](performance.json). Файлы скачаны с
Modrinth CDN; контрольные суммы сверены, содержимое ZIP прочитано,
`META-INF/mods.toml` проверен: Minecraft `[1.20,1.21)`, Forge `46.0.1+`,
что соответствует установленным Minecraft 1.20.1 и Forge 47.4.10.
Дополнительных обязательных зависимостей нет.

Конфиги этих модов отсутствовали и вручную не создавались: при первом
запуске применяются стандартные настройки. Опциональные функции ModernFix
вручную не включались. JAR добавлены во время запущенной игры и подключатся
при следующем запуске. Исходники проекта не менялись, сборка не требовалась:
установлены готовые JAR. Эффект на FPS и совместимость всего модпака
внутри игры пока не подтверждены.

Игровое тестирование не выполнялось — проверьте изменения внутри игры.
Перезапуск — через проектный ярлык, мир — `STALCRAFT Zone`:

1. Проверить загрузку мира и моделей, оружие TaCZ, инвентарь Modern UI,
   декор и склоны FramedBlocks с активным shader pack.
2. Пройти одинаковый маршрут с прогрузкой чанков и повторить его;
   сравнить FPS, задержки кадров и расход памяти.
3. Проверить бой с NPC, сохранение и повторное открытие мира.

Откат при закрытой игре: переименовать в `minecraft/mods/`
`modernfix-forge-5.27.85+mc1.20.1.jar` и `ferritecore-6.0.1-forge.jar`,
добавив к каждому имени `.disabled`. Это отключает оба мода без удаления
их файлов; для повторного включения убрать суффикс. После отката обновить
статус в этом каталоге. Временные файлы скачивания удалены.

### Обновление оптимизаций (10 декабря 2026)

10 декабря 2026 в `Project Y - TaCZ` при закрытой игре выполнены три правки
производительности (метаданные и SHA-512 зафиксированы в [performance.json](performance.json)):

1. **Radium `0.12.4`** (`radium-mc1.20.1-0.12.4+git.26c9d8e.jar`) установлен взамен
   `canary-mc1.20.1-0.3.3.jar` (переименован в `.disabled`), чтобы не было
   конфликта двух Forge-портов Lithium.
2. **ImmediatelyFast `1.5.5+1.20.4-forge`** (`ImmediatelyFast-Forge-1.5.5+1.20.4.jar`)
   установлен взамен несовместимой `1.2.4+1.20.1` (оставлена `.disabled`).
   По байткоду подтверждена поддержка `net.irisshaders.iris.vertices.ImmediateState`
   и `ExtendingBufferBuilder` из Oculus `1.8.0`. В `config/immediatelyfast.json`
   отключены `font_atlas_resizing`, `hud_batching` и `fast_text_lookup` для
   безопасной работы с Modern UI; сохранены `map_atlas_generation`,
   `fast_buffer_upload` и универсальный батчинг сущностей/мира.
3. **ModernFix** (`config/modernfix-mixins.properties`): добавлены пользовательские
   переопределения `mixin.perf.dynamic_resources=true` и
   `mixin.perf.faster_item_rendering=true`.

Откат при закрытой игре:
- Radium -> Canary: переименовать `radium-mc1.20.1-0.12.4+git.26c9d8e.jar` в `.disabled` и убрать `.disabled` у `canary-mc1.20.1-0.3.3.jar.disabled`.
- ImmediatelyFast: переименовать `ImmediatelyFast-Forge-1.5.5+1.20.4.jar` в `.disabled`.
- ModernFix: удалить последние две строки (`mixin.perf.dynamic_resources=true`, `mixin.perf.faster_item_rendering=true`) из `config/modernfix-mixins.properties`.

## Результат пробных установок генерации кадров

14 октября 2026 FrameGen удалён по запросу пользователя: он сообщил,
что этот мод тоже работает плохо. В активном `minecraft/mods` нет
FrameGen, GGTU или Super Resolution. Настройки Oculus/Hysteria сохранены;
`config/framegen-client.toml` оставлен как пользовательская конфигурация
и без мода не применяется. Метаданные обновлены в [framegen.json](framegen.json).
Игровое тестирование агентом не выполнялось; оценки работы модов получены
от пользователя. Приведённые ниже сведения относятся к завершённой установке.

14 октября 2026 по запросу пользователя GGTU заменён на FrameGen `1.3`
для Forge `1.20.1`: пользователь сообщил, что GGTU работает плохо.
Прежний JAR убран из `mods`, конфиг `resolutionscaler.json` убран из активной
папки конфигурации; оба сохранены в резервной папке. История установок и пути
отката — [ggtu.json](ggtu.json) и [super-resolution.json](super-resolution.json).

FrameGen скачан с официального CDN CurseForge, file ID `8940742`.
Все записи JAR проверены на чтение, байткод соответствует Java 17,
метаданные требуют только Forge `47+` и Minecraft `[1.20.1,1.20.2)`.
SHA-512 вычислена для скачанного файла и сверена с установленной копией;
эталонная контрольная сумма от CurseForge не получена. URL, хеш, версия
и резервная папка — [framegen.json](framegen.json).

Настройки самого FrameGen оставлены стандартными: генерация включена,
один дополнительный кадр на реальный (примерно ×2), счётчик включён,
кэширование HUD выключено, режим шейдеров `EXPERIMENTAL`.
`config/framegen-client.toml` создаётся Forge при первом запуске.
Настройки Oculus, Hysteria и Forge сохранены без изменений; на момент
установки Hysteria выбран, но `enableShaders=false`. Не включать шейдеры
автоматически при синхронизации этого профиля.

Ручной тест: запуск только через `Project Y - TaCZ.lnk`, мир `STALCRAFT Zone`.
F9 переключает генерацию, F10 открывает настройки FrameGen; проверить
конфликт назначений в управлении. Начать с ×2 и сравнить плавность камеры,
прицелы/перезарядку TaCZ, инвентарь/ПДА Modern UI, JourneyMap, фонари,
аномалии и движение NPC. Затем отдельно проверить с включённым Hysteria.
Генерируемые кадры оценивать по счётчику FrameGen, а не только F3.
Метод не восстанавливает независимое движение сущностей и частиц;
возможны артефакты на вновь открывающихся участках изображения.
Игровое тестирование не выполнялось.

Отключение при закрытой игре: добавить `.disabled` к имени
`minecraft/mods/framegen-1.3-forge-1.20.1.jar`. Возврат GGTU требует также
восстановить его JAR и `config/resolutionscaler.json` из резервной папки.
После отката обновить каталог; одновременно оба мода не включать.

## Ресурс-паки

| Ресурс-пак | Версия | Статус |
|---|---:|---|
| `STALKER_X256_PACK_1.20.1_Adapted.zip` | адаптация `Stalker_x256_pack_1.5.2-1.8` под Minecraft `1.20.1` | установлен и включён |
| Fresh Moves | `v3.1`, no animated eyes | установлен, не включён |
| `Project_Y_Atmosphere.zip` | `v1`, pack format `15` | JSON-настройки AmbientSounds, записи ветра/листвы и шагов; исходники `_dev/assets-source/atmosphere/pack/`. Трава теперь рисуется геометрией и шейдером в `05-raidpack-content`, прежние blockstates с изображениями пучков удалены |

### Шейдеры и звуковой профиль

`Project_Y_Zone_Lite.zip` — собственная облегчённая альтернатива Hysteria:
прямой рендер, игровой lightmap/AO, дымка, цветокоррекция и ветер;
без карт теней, объёмных лучей и отражений. Пресеты Lite, Clarity, Bleak.
Исходники, сборка и установка —
[Zone Lite](../../assets-source/zone-lite/README.md).
Фактический FPS и совместимость внутри игры требуют ручной проверки.

Hysteria Shaders `1.2.1` поставляется с профилем `project-y-bleak-realistic-v1`:
приглушённые цвета, умеренный туман, нейтральный лунный свет, слабый bloom;
виньетка, motion blur, глубина резкости и северное сияние выключены.
Солнце и луна — процедурные (`VANILLA_SUN=false`, `VANILLA_MOON=false`),
чтобы избежать квадратной подложки текстур STALKER-пака.
Тени — `2048`, дистанция `128` блоков; FPS внутри игры не проверялся.
Локальный ZIP Hysteria содержит прежние правки `settings.glsl` и
`separateEntityDraws=false`; установщик сохраняет его. Настройки профиля
поставляются отдельно в `overrides/shaderpacks/*.zip.txt`. Оригинальный ZIP
скачивается только при отсутствии локального файла, в Git не копируется.

Версии, URL и SHA-512 — [atmosphere.json](atmosphere.json).
Установка, откат и игровые проверки —
[atmosphere.md](../../docs/workflow/atmosphere.md).

### Оружейное освещение

Оружейный Nightstick использует собственный серверный фонарь Project Y и
штатное освещение Minecraft; сторонние Open Lights и TACZ Open Lights удалены.
`_dev/tools/configure-weapon-flashlight.ps1` удаляет старые jar/конфиги и
возвращает клавишу N собственному фонарю после успешной сборки.
Штатный TCT Flashlight сохраняет отдельные предметы. Устройство и проверки —
[weapon-flashlight.md](../../docs/workflow/weapon-flashlight.md).

### TaCZ gun packs

| Gun pack | Роль | Статус |
|---|---|---|
| `00_project_y_ammo_boxes.zip` | единый набор открытых коробок патронов TaCZ в стиле STALKER; имя `00_` ставит его перед штатным gun pack TaCZ | поставляется Project Y и копируется в `minecraft/tacz/` |

При добавлении мода обновляй эту таблицу, проверяй совместимость с Minecraft `1.20.1`/Forge и указывай, нужен ли ему отдельный адаптер в `mods/01-raidpack-core/src/main/java/.../compat/`.
