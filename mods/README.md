# Кастомные моды Project Y

В этой папке находятся только моды, написанные для Project Y. Числовой префикс задаёт порядок и помогает видеть архитектуру проекта без открытия файлов.

```text
mods/
├─ 01-project-y-core/          # реализован сейчас
├─ 02-project-y-ai/            # рабочий срез AI
├─ 03-project-y-extraction/    # рабочий прототип рейдов и экстракшена
├─ 04-project-y-zone/          # ядро симуляции рейда
├─ 05-project-y-content/       # предметы контента и броня OFT Legacy
├─ 06-project-y-movement/      # автоматический подъём по склонам
├─ 07-project-y-medical/       # полевая медицина
├─ 08-project-y-builder/       # мост к локальному Codex-строителю
├─ 09-project-y-anomalies/     # аномальные поля Зоны
└─ 10-project-y-hideout/       # обустройство убежища, кухня и заказ снаряжения
```

Каждый самостоятельный мод должен иметь собственные `src/`, описание и, при
необходимости, отдельный Gradle-модуль. Сейчас Gradle собирает единый jar из
исходников `01-project-y-core`, `02-project-y-ai`, `03-project-y-extraction`,
`04-project-y-zone`, `05-project-y-content`, `06-project-y-movement`,
`07-project-y-medical`, `08-project-y-builder`, `09-project-y-anomalies`
и `10-project-y-hideout`;
список подключённых каталогов лежит в `_dev/build.gradle`.
