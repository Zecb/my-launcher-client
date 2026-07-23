# MyClient Launcher

`MyClient Launcher` — Windows-лаунчер Minecraft Java Edition на C#/.NET 10 и WPF. Он использует официальный Microsoft OAuth, проверяет наличие Java Edition через CmlLib, устанавливает официальные файлы Minecraft из официальных источников, отдельно обновляет пользовательский клиент по подписанному манифесту и обновляет собственную установленную сборку через Velopack.

Проект добавлен рядом с существующим Fabric-клиентом и не удаляет его Gradle-сборку. Лаунчер не содержит cracked/offline mode, не принимает пароль Microsoft и не распространяет оригинальные JAR/assets Minecraft с собственного сервера.

## Возможности

- WPF/MVVM, DI, русская тёмная тема и резервная английская локализация;
- единственный экземпляр приложения с активацией уже открытого окна;
- Microsoft OAuth в системном браузере, несколько аккаунтов и DPAPI-защищённый MSAL cache;
- проверка игрового профиля/права Java Edition;
- установка Minecraft 1.21.4 и Fabric Loader 0.16.14 через CmlLib.Core;
- поиск и проверка Java 21 x64;
- потоковые загрузки, до четырёх файлов одновременно, retry и HTTP Range;
- SHA-256 каждого файла, RSA-PSS/SHA-256 подпись манифеста и защита путей;
- staging → verify → backup → apply → verify → commit с журналом и rollback;
- Managed Files Only по умолчанию и подтверждаемый Strict Modpack;
- repair управляемых файлов без изменения saves/screenshots/resourcepacks;
- Velopack stable/beta self-update;
- безопасный текстовый новостной блок, Serilog и диагностический отчёт без токенов;
- 70 unit/integration тестов и три GitHub Actions workflow.

## Требования

- Windows 10/11 x64;
- .NET 10 SDK для разработки; опубликованная self-contained сборка SDK не требует;
- Visual Studio 2026/2022 с поддержкой .NET 10 либо Rider/VS Code;
- Java 21 x64 для Minecraft 1.21.4;
- зарегистрированное Microsoft Entra application и собственная лицензия Minecraft Java Edition;
- HTTPS-хостинг файлов клиента либо GitHub Releases.

Установить SDK можно с официальной страницы .NET, затем проверить:

```powershell
dotnet --info
```

## Сборка и тесты

Откройте `MyClientLauncher.sln` или выполните из корня:

```powershell
dotnet restore MyClientLauncher.sln --configfile NuGet.Config
dotnet build MyClientLauncher.sln -c Debug --no-restore
dotnet build MyClientLauncher.sln -c Release --no-restore
dotnet test MyClientLauncher.sln -c Release --no-build -- --minimum-expected-tests 1 --report-xunit-trx
dotnet format MyClientLauncher.sln --verify-no-changes --no-restore
```

Запуск разработки:

```powershell
dotnet run --project src/MyClientLauncher.App/MyClientLauncher.App.csproj
```

Публикация portable self-contained проверки:

```powershell
dotnet publish src/MyClientLauncher.App/MyClientLauncher.App.csproj -c Release -r win-x64 --self-contained true -o artifacts/win-x64
```

## Первичная конфигурация

Замените значения `REPLACE_ME` в `src/MyClientLauncher.App/appsettings.json`. При незаполненных значениях приложение не отправляет запросы на фиктивные адреса: оно открывает первичную настройку и сообщает отсутствующие поля.

| Поле | Значение |
|---|---|
| `Product.SupportUrl` | HTTPS-страница поддержки |
| `Updates.LauncherUpdateUrl` | URL Velopack release feed/GitHub source |
| `Updates.ClientManifestUrl` | абсолютный HTTPS URL `manifest.json` |
| `Updates.ClientManifestSignatureUrl` | абсолютный HTTPS URL `manifest.sig` |
| `Updates.NewsUrl` | абсолютный HTTPS URL текстовых новостей JSON |
| `Updates.ManifestPublicKeyPem` | публичный RSA key в PEM, newline задаются как `\n` |
| `Authentication.MicrosoftClientId` | Application (client) ID из Microsoft Entra |

Конфигурацию можно переопределять переменными окружения с префиксом `MYCLIENT_`, например `MYCLIENT_Authentication__MicrosoftClientId`. Секретов в этих параметрах нет: Microsoft client ID и RSA public key являются публичными.

### Microsoft Client ID

1. В Microsoft Entra admin center создайте App registration.
2. Выберите тип аккаунтов, включающий personal Microsoft accounts.
3. В Authentication добавьте платформу **Mobile and desktop applications** и redirect URI `http://localhost`/рекомендованный MSAL desktop redirect.
4. Разрешите public client flow. Client secret для desktop-приложения не создавайте и не встраивайте.
5. Скопируйте Application (client) ID в `Authentication.MicrosoftClientId`.
6. Настройте приложение/партнёрские разрешения Xbox/Minecraft согласно актуальной политике Microsoft и CmlLib. Реальный вход требует аккаунта с приобретённой Java Edition.

Лаунчер открывает системный браузер. Пароль, access token и refresh token не показываются UI и не отправляются на сервер проекта; MSAL cache хранится через Windows DPAPI в `%LocalAppData%\MyClientLauncher\accounts`.

## Ключи манифеста

Создайте отдельную RSA-пару не менее 3072 bit:

```powershell
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out client-manifest-private.pem
openssl pkey -in client-manifest-private.pem -pubout -out client-manifest-public.pem
```

`client-manifest-private.pem` не коммитьте. `.gitignore` блокирует типовые имена, но ответственность за secret scanning остаётся у владельца. Содержимое public key вставьте в `ManifestPublicKeyPem`. Private key храните локально в защищённом хранилище и в GitHub Actions Secret `CLIENT_MANIFEST_PRIVATE_KEY`.

## Генерация клиентского манифеста

Подготовьте каталог только с собственными/разрешёнными файлами. Не кладите туда Minecraft JAR, libraries или assets.

```powershell
$env:CLIENT_MANIFEST_PRIVATE_KEY = Get-Content .\client-manifest-private.pem -Raw
dotnet run --project tools/ManifestGenerator -- `
  --input .\client-payload `
  --output .\artifacts\client-1.0.0 `
  --client-id my-client `
  --version 1.0.0 `
  --channel stable `
  --minimum-launcher-version 1.0.0 `
  --minecraft-version 1.21.4 `
  --loader-type fabric `
  --loader-version 0.16.14 `
  --base-url https://example.com/client/1.0.0/
```

Для вычисления `removedFiles` добавьте `--previous-manifest path\to\previous\manifest.json`. Утилита подписывает точные UTF-8 bytes `manifest.json` RSA-PSS/SHA-256 и сохраняет base64 в `manifest.sig`.

## Релизы

### Первый релиз клиента

1. Подготовьте файлы в `client-payload/` либо настройте шаг копирования Gradle artifact в workflow.
2. Добавьте GitHub Secret `CLIENT_MANIFEST_PRIVATE_KEY`.
3. Замените `GITHUB_OWNER`, `GITHUB_REPOSITORY` и base URL в workflow/конфигурации.
4. Создайте tag `client-v1.0.0` и отправьте его.
5. Проверьте draft release, `manifest.json`, `manifest.sig` и файлы; публикуйте только после проверки URL.

### Первый релиз лаунчера

1. Настройте `Updates.LauncherUpdateUrl`.
2. Создайте tag `launcher-v1.0.0`.
3. Workflow соберёт/test/publish `win-x64`, создаст Velopack packages и draft GitHub Release.
4. После загрузки всех assets workflow переводит release из draft в published. Существующий tag/release не перезаписывается.

Для Windows code signing задайте `WINDOWS_CERTIFICATE_BASE64` и `WINDOWS_CERTIFICATE_PASSWORD`. Без сертификата workflow явно выпускает неподписанную тестовую сборку. Для публичного распространения подпись Authenticode настоятельно рекомендуется.

## Локальная проверка обновления

Debug-сборка разрешает HTTP только для loopback. Поднимите локальный сервер файлов, укажите localhost URL в `appsettings.Development.json`, сгенерируйте манифест с соответствующим base URL и public key. Release допускает только HTTPS. Никогда не отключайте TLS или проверку подписи.

Self-update Velopack полноценно проверяется только из установленного Velopack package; portable запуск корректно пропускает проверку self-update.

## Пользовательские данные и восстановление

Managed Files Only меняет лишь файлы из манифеста и `removedFiles`. Автоматически защищены:

- `saves/**`;
- `screenshots/**`;
- `resourcepacks/**`;
- `shaderpacks/**`;
- `logs/**`;
- `servers.dat` и `options.txt`.

Strict Modpack удаляет лишнее только в `managedDirectories` и только после явного предупреждения. Кнопка «Восстановить файлы» заново проверяет подпись, размеры и SHA-256 и скачивает лишь отсутствующие/повреждённые управляемые файлы.

## Каталоги и логи

- `%AppData%\MyClientLauncher\settings.json` — атомарные настройки и `.bak`;
- `%LocalAppData%\MyClientLauncher\accounts` — DPAPI-защищённый token cache;
- `%LocalAppData%\MyClientLauncher\logs` — ежедневные логи и отдельные ошибки;
- `%LocalAppData%\MyClientLauncher\cache` — новости;
- каталог клиента `.myclient-update` — staging/backup/journal транзакции.

В UI есть «Открыть папку логов». Сообщение пользователю содержит короткий текст и Error ID; стек и этап находятся в structured log. Токены, private keys и OAuth codes не журналируются.

## Брендинг

Название меняется в `Product.Name`, assembly metadata и workflow `--packTitle`. Placeholder `MC` находится в `MainWindow.xaml`; замените его локальным PNG/ICO resource и задайте `ApplicationIcon` в csproj. Не загружайте исполняемый HTML/JavaScript для новостей.

Подробности: [архитектура](docs/ARCHITECTURE.md), [манифест](docs/MANIFEST.md), [релизы](docs/RELEASES.md), [модель безопасности](docs/SECURITY.md).

## Ограничения

- реальные Microsoft login, entitlement и скачивание Minecraft невозможно подтвердить без вашего Client ID, лицензированного аккаунта и сети;
- Java автоматически не скачивается: пользователь выбирает доверенную Java 21 либо установленный официальный runtime;
- Authenticode требует сертификата владельца;
- URL/owner/repository, production RSA public key и release permissions настраивает владелец;
- приложение ориентировано на Windows x64; CI release запускается на `windows-latest`.
