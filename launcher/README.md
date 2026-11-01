# Project Y Launcher

Самостоятельный Windows x64 лаунчер: **Electron 45 / HTML / CSS**, версия 0.2.0.
Установка, авторизация и запуск работают в отдельном встроенном Java 17 процессе.
Modern UI относится только к игровым экранам; из настольного лаунчера он удалён
по уточнению пользователя от 25.10.2026.
Игровые классы, установленный Prism, Node и PowerShell-скрипты игроку не нужны.
Оформление использует графитовую/янтарную тему проекта и существующую иллюстрацию
главного меню. Minecraft и Forge закреплены на 1.20.1 / 47.4.10.

Статус: **локальная alpha реализации**, требует ручной проверки окна и игрового
цикла пользователем. Публичный игровой выпуск пока не создан. По ответу владельца
от 25.10.2026 хранилище и Microsoft client ID ещё не зарегистрированы; подготовлено
их подключение через `distribution/bootstrap.example.json`. Пустая конфигурация
позволяет открыть приложение, но не выдаёт фиктивную загрузку или вход.

## Сборка

Из корня репозитория, без запуска игры и без копирования модов в Prism:

```powershell
& .\launcher\build.ps1
```

На машине сборки нужны JDK 17 и Node.js 22.12+ (использован Node 24).
Скрипт запускает Java/Node тесты, собирает Java через `jlink`, проверяет приватный
канал команд и упаковывает Electron с собственными runtime в Windows EXE:

```text
launcher/build/electron/Project Y Launcher-win32-x64/Project Y Launcher.exe
launcher/build/electron/ProjectYLauncher-0.2.0-windows-x64.zip
```

EXE запускают вместе со всей папкой приложения, включая `resources/backend`.
Пользователь скачивает ZIP и распаковывает в отдельный каталог. Установщик
NSIS/MSIX пока не создаётся: эта сборка переносимая. Папка игры и персонажи
отделены от приложения. Удаление/замена папки лаунчера не удаляет игровые данные.

Конфигурация публичной сборки: `build.ps1 -Bootstrap C:\release\bootstrap.json`.
Она содержит URL каналов, публичный Ed25519-ключ и public client ID Microsoft;
служебных токенов, client secret и закрытого ключа в ней нет.

## Что реализовано

- Главное окно, обновления, настройки, вход/выход из Microsoft, выбор каталога,
  RAM и канала, установка/repair, прогресс и отмена загрузки.
- Electron renderer изолирован и sandboxed, без Node API и внешних страниц.
  Main принимает только фиксированные команды через preload/contextBridge.
  Ядро подключено через приватные stdin/stdout pipes; токены не уходят в JS/DOM.
  Закрытие окна при работающей игре оставляет Java-ядро держать update lock до выхода.
- Отдельная Java 17 x64 игры из закреплённого ZIP; установленная Java пользователя
  не используется. Версия/архитектура проверяются по `release`, файлы — по receipt.
- Метаданные Mojang, SHA-1 официальных файлов, assets, natives, logging, правила
  Windows/feature flags, слияние библиотек Forge и vanilla, шесть client processors
  официального Forge Installer. Игра при установке не запускается.
- Microsoft OAuth PKCE/state через системный браузер и loopback callback;
  Xbox → XSTS → Minecraft profile, настоящий UUID, refresh/logout. Refresh token
  хранится под Windows DPAPI текущего пользователя, с ограниченным ACL.
- Launch plan и Java argfile с учётом пробелов, кириллицы, module path и раннего
  агента. Access token не выводится в командной строке ОС или логе лаунчера.
- SHA-256 кэш, четыре загрузки контента и шесть assets одновременно, Range,
  зеркала, таймаут чтения, повтор/отмена, проверка каждого файла.
- Подписанный Ed25519 канал и descriptor, expiry и watermark против старого канала.
- Подготовка файлов до активации, durable-журнал и восстановление после сбоя;
  старые управляемые файлы хранятся в `rollback`, неизвестные файлы не удаляются.
- Обновление принятой карты только в `game/projecty/projecty-world`; `saves`,
  JourneyMap, screenshots и options.txt не входят в управляемую область.
- Отдельное обновление приложения: проверка подписанного descriptor, загрузка
  установщика, повторная проверка SHA-256 перед явной командой пользователя.

## Хранение и доставка

Подробная схема, решения по хостингу и команды выпуска:
[distribution/README.md](../distribution/README.md).

По умолчанию данные в `%LOCALAPPDATA%\ProjectY`, каталог можно сменить.
Кэш и настройки Chromium находятся отдельно в `%APPDATA%\ProjectYLauncher`;
аккаунт и игровые токены туда не передаются.
Смена папки выбирает другую установку; перенос существующих персонажей
автоматически не выполняется. Авторский Prism instance выбирать нельзя.

```text
ProjectY/
  settings.json, account.dpapi       настройки и сессия текущего пользователя
  launcher-state/                    current, подписанные watermarks, журнал, PID
  cache/sha256/                      неизменяемые загрузки, .partial для докачки
  cache/assets/                      ресурсы Mojang
  runtimes/<sha256>/<java-home>/     закреплённая Java игры
  versions/<release>-<uuid>/         библиотеки, outputs Forge, natives и launch plan
  staging/<uuid>/                   подготовка до активации
  rollback/<uuid>/                  прежние управляемые файлы
  game/
    mods/, config/, defaultconfigs/, resourcepacks/, shaderpacks/, tacz/
    project-y-agent/project-y-early-agent.jar
    projecty/projecty-world/         активная база для НОВЫХ персонажей
    saves/                          независимые персонажи пользователя
    options.txt, journeymap/, screenshots/, logs/
```

Кэш содержит только исходные загрузки; файлы копируются без hardlinks, чтобы игра
не могла испортить доверенный кэш. Конфиги с `policy=seed` устанавливаются один раз;
repair сохраняет существующие пользовательские значения. Управляемые config
разрешены только при осознанной фиксации в lock. Миграции отдельных TOML-ключей,
импорт Prism и автоматическое уменьшение старого кэша/rollback пока не реализованы.
Для ручной очистки — только при закрытой игре, оставляя текущую версию/Java/миры.

## Неигровая проверка

```powershell
_dev\gradlew.bat -p launcher test
# Явно выбранная интеграционная проверка: скачивает реальные официальные файлы,
# запускает только установочные processors Forge. Minecraft НЕ запускает.
_dev\gradlew.bat -p launcher provisionSmoke
# Удаляет только временные fixtures проверки из launcher/build, сохраняя пакеты/отчёты.
_dev\gradlew.bat -p launcher cleanupFixtures
```

CLI поставляется в `launcher/build/install/project-y-launcher/bin/`:

```powershell
& '.\launcher\build\install\project-y-launcher\bin\project-y-launcher.bat' help
& '.\launcher\build\install\project-y-launcher\bin\project-y-launcher.bat' verify 'D:\ProjectY'
```

CLI не содержит команды запуска игры. `check`, `install`, `verify`, `diagnose`,
`inventory`, `template`, `pack`, `keygen`, `sign`, `channel` работают отдельно от UI.
Передавайте путь bootstrap через `JAVA_OPTS=-Dprojecty.bootstrap=...`, если конфиг
не находится в текущем каталоге. Diagnostics включает версии/список повреждённых
файлов, без токенов, сохранений, личных логов или абсолютных путей пользователя.

## Что требуется перед выдачей игрокам

1. Собственный public client ID Microsoft с разрешённой цепочкой Minecraft API;
   зарегистрировать redirect `http://localhost/callback` для desktop/public client.
   Реальный вход и refresh подтверждает пользователь, без передачи токенов ИИ.
2. Хранилище HTTPS, канал, приватный ключ у издателя и публичный ключ в приложении.
3. Полный рассмотренный `player` lock: выбранные сторонние моды/ресурсы, права,
   прямые ссылки авторов, версия Java и собственный player JAR/ранний агент.
   Инвентаризация dev instance сама по себе таким lock не является. AI builder,
   WorldEdit, Spark и экспериментальные ресурсы не включать без решения о профиле.
4. Принятый защищённый шаблон `projecty-map`, экспорт чистой производной копии,
   проверенные хеши и выпуск. Эта разработка не является приёмкой рабочего мира.
5. Authenticode-подпись Electron EXE/будущего установщика и испытания чистой Windows 10/11 x64,
   кириллицы, DPI/GPU. Ed25519-подпись канала не заменяет Authenticode.
6. Ручные проверки: окно/навигация, установка, Microsoft, игровой старт, два
   персонажа, повторный вход, обновление карты, repair и запрет update при игре.

Игровое тестирование не выполнялось — проверьте изменения внутри игры:
самостоятельный запуск, ранний агент, создание и сохранение двух персонажей,
обновление карты для нового персонажа при сохранности старых.
