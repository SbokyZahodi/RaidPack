# Кастомные моды RaidPack

В этой папке находятся только моды, написанные для RaidPack. Числовой префикс задаёт порядок и помогает видеть архитектуру проекта без открытия файлов.

```text
mods/
├─ 01-raidpack-core/          # реализован сейчас
├─ 02-raidpack-ai/            # рабочий срез AI
├─ 03-raidpack-extraction/    # рабочий прототип рейдов и экстракшена
├─ 04-raidpack-zone/          # ядро симуляции рейда
├─ 05-raidpack-content/       # предметы контента и броня OFT Legacy
├─ 06-raidpack-movement/      # автоматический подъём по склонам
├─ 07-raidpack-medical/       # полевая медицина
├─ 08-raidpack-builder/       # мост к локальному Codex-строителю
├─ 09-raidpack-anomalies/     # аномальные поля Зоны
└─ 10-raidpack-hideout/       # обустройство убежища, кухня и заказ снаряжения
```

Каждый самостоятельный мод должен иметь собственные `src/`, описание и, при
необходимости, отдельный Gradle-модуль. Сейчас Gradle собирает единый jar из
исходников `01-raidpack-core`, `02-raidpack-ai`, `03-raidpack-extraction`,
`04-raidpack-zone`, `05-raidpack-content`, `06-raidpack-movement`,
`07-raidpack-medical`, `08-raidpack-builder`, `09-raidpack-anomalies`
и `10-raidpack-hideout`;
список подключённых каталогов лежит в `_dev/build.gradle`.
