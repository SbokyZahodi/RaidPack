# Структура Project Y

Корень проекта намеренно минимальный: в нём находятся только собственные моды,
описание, правила и локальный игровой ярлык. Ярлык создаётся скриптом и не
хранится в Git. Всё, что относится к разработке и сборке, находится в `_dev/`.

```text
F:/project-y/
├─ PROJECT_DESCRIPTION.md             # описание проекта
├─ PROJECT_RULES.md                   # обязательные правила
├─ Project Y - TaCZ.lnk               # локальный, создаётся setup-project.ps1
├─ mods/                              # собственные моды по порядку
│  ├─ 01-project-y-core/              # текущий реализованный мод
│  │  └─ src/                         # его код и runtime-ресурсы
│  ├─ 02-project-y-ai/                # заготовка AI
│  ├─ 03-project-y-extraction/        # заготовка экстракшена
│  ├─ 04-project-y-zone/              # заготовка Зоны
│  ├─ 05-project-y-content/           # контент и броня
│  └─ 06-project-y-movement/          # подъём по склонам
├─ _dev/                              # служебная зона разработки
│  ├─ .project/                       # машинные настройки окружения
│  ├─ assets-source/                  # raw-ассеты
│  ├─ docs/                           # подробная документация
│  ├─ modpack/                        # переносимые overrides и каталог модов
│  ├─ scripts/                        # служебные скрипты
│  ├─ tools/                          # проверки, утилиты и внешний Zone Studio
│  ├─ build-mod.bat                   # сборка и копирование jar
│  ├─ build/ и .gradle/               # генерируемые Gradle-данные, не в Git
│  ├─ run/                            # Gradle dev-runtime, не в Git
│  └─ gradle*.{bat,properties}        # Gradle toolchain и версии
└─ .gitignore и .gitattributes         # служебные файлы Git
```

## Правила размещения

### Кастомные моды

Каждый собственный мод получает числовой префикс и собственную папку `mods/<номер-мода>/`. Внутри мода стандартная структура Forge:

```text
mods/<номер-мода>/
├─ README.md
└─ src/
   ├─ main/java/                      # код
   ├─ main/resources/                 # runtime-ресурсы
   └─ test/                           # тесты
```

Сейчас корневой Gradle-проект собирает `mods/01-project-y-core`. Следующие моды пока являются заготовками и подключатся к сборке после появления исходного кода.

### Служебная зона

`_dev/` не содержит исходников Java-мода. В ней хранятся ForgeGradle,
документация, конфигурация модпака, поставляемый resource pack, проверки и
генерируемые каталоги.

- `_dev/build/`, `_dev/.gradle/` — генерируются Gradle;
- `_dev/run/` — только Gradle dev-runtime;
- `_dev/assets-source/` — место для будущих материалов до конвертации;
- `_dev/modpack/` — переносимая часть сборки;
- Prism instance — внешний runtime по пути из `_dev/.project/project.json` или
  переменной `PROJECT_Y_PRISM_INSTANCE`.

Полную папку Prism instance в проект не копируем: там находятся saves, логи, кэш и пользовательские настройки.

### Внешний Zone Studio

`_dev/tools/zone-editor-web/` — самостоятельное локальное web-приложение для
разметки мира. Оно читает `.mca` без запуска Minecraft, подгружает только
видимое окно чанков и сохраняет `project_y_zones.json` рядом с миром. Мод
`01-project-y-core` импортирует этот sidecar командой `/projecty zones import`.
