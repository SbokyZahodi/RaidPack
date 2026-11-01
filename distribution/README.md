# Хранение и выпуск Project Y

Решение от 25.10.2026, реализация — [launcher/](../launcher/README.md).
Исходный private GitHub-репозиторий остаётся рабочим местом разработчика.
В приложение не встраивается PAT или другой доступ к исходникам.
Хранилище и Microsoft app ещё не созданы: владелец попросил подготовить подключение.

## Где хранить

**Основная схема — S3-совместимое объектное хранилище с собственным HTTPS-доменом.**
Его можно менять без изменения протокола лаунчера: все источники находятся в
подписанных JSON, у файла может быть несколько URL. Для каждой целевой страны
нужно проверить доступность основного хранилища и независимого зеркала.

Cloudflare R2 с custom domain подходит по модели расходов: исходящий трафик R2
не тарифицируется, оплачиваются хранение и операции. `r2.dev` предназначен
для разработки и имеет ограничения, поэтому production использует custom domain.
Это вариант для подключения, а не уже заведённый сервис. Если доступность
Cloudflare в регионе игроков неудовлетворительна, выбирайте другого S3-провайдера
и при необходимости CDN. Протокол и ключи при этом сохраняются.
Источники: [R2 pricing](https://developers.cloudflare.com/r2/pricing/),
[public buckets](https://developers.cloudflare.com/r2/buckets/public-buckets/).

**GitHub Releases** удобен как append-only архив выпусков и резервное зеркало.
Публичный release-repository можно сделать отдельно от закрытых исходников.
На один asset действует предел менее 2 GiB и до 1000 assets на release; полный
шаблон содержит много файлов, поэтому объекты карты удобнее хранить в S3, а
GitHub-архивы оставить для ручного восстановления и истории.
[Официальные лимиты GitHub](https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases#storage-and-bandwidth-quotas).
Существующие map releases не изменяются. Старые multipart 7z архивы остаются
историей; лаунчер v1 скачивает готовые файлы шаблона по хешам и не требует 7-Zip.

Яндекс.Диск можно использовать как ручное зеркало архивов. Публичная страница
Диска не является прямым URL файла; без разрешения API временной ссылки её
не надо помещать в `urls`. В текущем клиенте такой resolver не реализован.

## Формат объектов

```text
objects/<sha256>                         неизменяемые байты модов/конфигов/файлов карты
releases/<release-id>.signed.json         неизменяемый подписанный descriptor
channels/alpha.signed.json               короткоживущий подписанный указатель
channels/stable.signed.json
launcher/ProjectYLauncher-<version>.exe   неизменяемый per-user installer
launcher/channel.signed.json             подписанное обновление приложения
```

Объекты и releases получают `Cache-Control: public,max-age=31536000,immutable`.
Channels — `Cache-Control: no-cache,max-age=0`, не кешировать долгим CDN TTL.
HTTPS и SHA-256 обязательны; подпись Ed25519 проверяется по публичному ключу
из приложения. JSON хранится в envelope: `payload=base64(точные UTF-8 байты)`,
`signature=base64(Ed25519(payload bytes))`. Канонизация JSON не требуется.

`sequence` — глобально растущий номер совместимого игрового выпуска; при promotion
alpha → stable сохраняйте единый порядок, но подпишите descriptor нужного канала.
Канал хранит SHA-256 **payload release.json**, не хеш envelope. `expires` имеет
срок 1–30 дней. Для продления канала с тем же release/sequence переподписывается
только новый expiry указателя; сам release не меняется. Если издатель не продлил
канал, установленная целая версия остаётся локально, но обновление отклоняется.
Для нового launcher installer свой монотонный sequence и expiry.

Неизвестная schema и понижение sequence блокируются. Автоматический downgrade
сохранений не предусмотрен. Ошибочный игровой выпуск исправляется новой PATCH
версией; никогда не заменяйте байты старого URL или объекта под тем же хешем.

## Почему карта доставляется отдельными файлами

Descriptor связывает release, версию модпака и map ID/version. Файлы карты
попадают только в `game/projecty/projecty-world`. Кэш использует SHA-256,
поэтому при следующем выпуске повторно не скачиваются совпадающие `.mca`/ресурсы.
Изменённый region скачивается целиком; бинарных патчей чанков нет. Подготовка
и активация всё равно требуют место для полной новой копии и прежней версии.

Персонажи в `game/saves` независимы. Старый персонаж сохраняет свою геометрию,
лут и прогресс, новый создаётся из обновлённого шаблона. Это соответствует
действующим правилам проекта. Нельзя автоматически раскатывать новую карту
в существующие `saves`: такая миграция требует отдельного игрового решения.

Публикуется только уже принятый защищённый шаблон, а не рабочий мир автора.
`template` создаёт производную копию, проверяет исходный SHA-256-манифест,
удаляет из **копии** `Data.Player`, сохраняет сериализованные worldgen/измерения
и генерирует новый манифест. Исходник проверяется повторно и не изменяется.
`pack` дополнительно проверяет отсутствие Player и наличие основного измерения.
Этот pipeline не запускает `prepare-character-template.ps1` и не принимает карту
за пользователя. Исторический путь канонических зон пока остаётся
`maps/stalwar-1.20.1/zones/project_y_zones.json`, текущий map ID — `projecty-map`.

## Подготовка первого payload

1. Отдельно собрать/выбрать player JAR и ранний агент. AI builder и developer
   инструменты не должны требоваться игрокам. Не копировать весь dev instance.
2. Выбрать сторонние JAR по каталогу и фактическим зависимостям карты.
   Для каждого проверить точные байты, версию, источник и способ распространения.
   `delivery=direct` скачивается у автора, `mirror` разрешает хранить копию,
   `owned` — собственный артефакт. Поля `license` и `attribution` обязательны.
   Не ставить `owned` чужим модам только для прохождения проверки.
3. Подготовить конфиги `seed`/осознанные managed-конфиги и только выбранные
   resource/shader/TaCZ packs. `seed` сохраняет пользовательские правки.
   Настройки языка/клавиш, импорт Prism и key-level migration — следующий этап;
   v1 не объявляет `options.txt` управляемым файлом.
4. После отдельной приёмки базы, при закрытой игре, экспортировать чистую
   производную карту командой `template`. Авторскую папку/снимок не изменять.
5. Зафиксировать Java 17 x64 ZIP: vendor/build, URL, SHA-256, размер архива,
   верхнюю папку JDK/JRE и лимит распакованных байтов. Использовать полный runtime
   с `java.desktop` для раннего агента. Forge Installer — официальный 47.4.10,
   размер `6078070`, SHA-256
   `1912760b4cb6b803d8a826de603c9076b1da71ec2765e9a1f8c1ca78f65278e3`.
6. Создать полный lock по [schema](schemas/lock.schema.json), draft descriptor
   по [release schema](schemas/release.schema.json). `files` draft может быть
   пустым до `pack`: он заполнит список из lock; map.templateSha256 уже должен
   совпадать с чистым экспортом. Явного разрешения недостающих зависимостей
   по принципу «latest» нет. Полный player lock сейчас ещё не утверждён.

## Команды издателя

Ниже `$cli` — скомпилированный Java CLI, не приложение игры. Все выходные каталоги
должны быть новыми; ключи держать вне репозитория и вне хранилища публичных объектов.

```powershell
$cli = '.\launcher\build\install\project-y-launcher\bin\project-y-launcher.bat'
& $cli keygen 'D:\ProjectY-Publisher\release.key' 'D:\ProjectY-Publisher\public.txt'

# Read-only инвентаризация для подготовки lock; результат требует рассмотрения.
& $cli inventory 'D:\PreparedClient\game' 'D:\ProjectY-Publisher\inventory.json'

# Только уже принятый защищённый шаблон, игра закрыта. Создаёт новую копию.
& $cli template 'D:\Accepted\projecty-world' 'D:\ProjectY-Publisher\map-payload'

# Собранный payload содержит относительные source из утверждённого lock.
& $cli pack 'D:\ProjectY-Publisher\payload' 'D:\ProjectY-Publisher\player-lock.json' `
  'D:\ProjectY-Publisher\draft-release.json' 'D:\ProjectY-Publisher\out\alpha-1' 'https://cdn.example.org/projecty'

& $cli sign 'D:\ProjectY-Publisher\out\alpha-1\release.json' 'D:\ProjectY-Publisher\release.key' `
  'D:\ProjectY-Publisher\out\alpha-1\release.signed.json'
& $cli channel 'D:\ProjectY-Publisher\out\alpha-1\release.json' `
  'https://cdn.example.org/projecty/releases/alpha-1.signed.json' 7 'D:\ProjectY-Publisher\out\alpha-1\channel.json'
& $cli sign 'D:\ProjectY-Publisher\out\alpha-1\channel.json' 'D:\ProjectY-Publisher\release.key' `
  'D:\ProjectY-Publisher\out\alpha-1\channel.signed.json'
```

`pack` проверяет все входные хеши и права перед созданием выхода; сторонние
`direct` файлы в каталог `objects` не копируются. Отсутствие права/неизвестный
source остаётся ошибкой, а не разрешается автоматической сменой политики.

Порядок загрузки через S3 CLI/CI издателя: **objects → signed release → проверка
доступности всех URL → channel последним**. Подготовленные команды ничего не
отправляют в сеть и не меняют GitHub Release. Ключи и S3 токены доступны только CI
издателя. Применить object versioning, backup ключа и политику append-only;
реальная настройка сервиса остаётся на подключение владельцем.

Пример будущего bootstrap (это адреса-заглушки, не рабочий канал):

```json
{
  "channels": {
    "alpha": "https://cdn.example.org/projecty/channels/alpha.signed.json",
    "stable": "https://cdn.example.org/projecty/channels/stable.signed.json"
  },
  "publicKey": "BASE64_X509_ED25519_PUBLIC_KEY",
  "microsoftClientId": "YOUR-REGISTERED-PUBLIC-CLIENT-ID",
  "launcherChannel": "https://cdn.example.org/projecty/launcher/channel.signed.json"
}
```

Для обновления приложения подготовить подписанный Authenticode per-user EXE
(NSIS/MSIX — отдельный будущий этап), создать [launcher descriptor](schemas/launcher-update.schema.json)
с URL/хешем/размером/новой версией и подписать той же командой `sign`.
Лаунчер скачает и проверит EXE; пользователь явно запускает его второй кнопкой.
EXE заменяет приложение после закрытия текущего окна; игровые данные вне app.
Переносимая ZIP-сборка пока обновляется вручную новой папкой: installer переводит
пользователя на установленную версию. Сам updater никогда не переписывает миры.

## Ограничения первой реализации

- Закрытые приглашения, временные signed URLs и user backend пока не реализованы.
  Для них потребуется backend; общий PAT внутрь лаунчера добавлять нельзя.
- Тонкие миграции пользовательских конфигов, учёт происхождения legacy-миров,
  импорт Prism, автоматическая очистка кэша/rollback и ротация ключа отложены.
- Существующий состав dev instance не является рассмотренным player-релизом.
  Публичный выпуск невозможен без полного lock и реальных аккаунтов издателя.
- Реальный вход Microsoft, окно Electron, установщик на чистой Windows и
  игровой цикл проверяет пользователь. Сборка и fixture-тесты это не заменяют.

Бюджет считать после измерения payload: хранение всех объектов/архивов,
количество GET (первый install и совпадающие регионы), трафик выбранного
провайдера и запас staging/rollback на диске игрока. R2 не берёт egress-плату,
но запросы и хранение имеют цену; бесплатный исходящий трафик не означает
нулевую стоимость проекта.
