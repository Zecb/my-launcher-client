# Архитектура

## Проекты

- `MyClientLauncher.Core` — независимые модели, состояния, SemVer, контракты, валидация манифеста/настроек и пользовательские исключения.
- `MyClientLauncher.Infrastructure` — HTTP, SHA-256, RSA-PSS, безопасные пути, JSON, DPAPI, новости и транзакционное обновление клиента.
- `MyClientLauncher.Minecraft` — официальный MSAL/CmlLib login, entitlement/profile, Java discovery, Fabric install и запуск процесса.
- `MyClientLauncher.Updater` — адаптер Velopack, stable/beta channel и apply/restart.
- `MyClientLauncher.App` — WPF View, ViewModel, команды, локализация, DI, логирование и single instance.
- `ManifestGenerator` — детерминированное сканирование payload, hashes, `removedFiles` и подпись private key.
- три test projects — доменные, инфраструктурные и Minecraft tests; network заменён управляемыми fake handlers.

Зависимости направлены внутрь: App → Infrastructure/Minecraft/Updater → Core. Core не зависит от UI, файловой системы, HTTP, CmlLib или Velopack.

## Поток запуска

1. `App.Main` вызывает `VelopackApp.Build().Run()` до WPF/DI.
2. Named mutex оставляет один процесс; второй сигнализирует первому через named event.
3. Загружаются appsettings и атомарные user settings.
4. Создаются единый `HttpClient`, adapters, Serilog и ViewModels.
5. Незавершённая update transaction восстанавливается до обычной работы.
6. Загружаются cached/news, silent MSAL account и проверка self-update.

Если обязательные значения равны `REPLACE_ME`, DI использует configuration-required service: он не делает сеть, а возвращает явную ошибку и оставляет мастер настройки доступным. Это production guard, не test mock.

## Состояния

`MainViewModel.State` принимает `Idle`, `CheckingLauncherUpdate`, `DownloadingLauncherUpdate`, `LauncherRestartRequired`, `CheckingClientFiles`, `DownloadingClientFiles`, `VerifyingClientFiles`, `ApplyingClientUpdate`, `RollingBack`, `ReadyToPlay`, `Authenticating`, `InstallingMinecraft`, `LaunchingMinecraft`, `GameRunning`, `Error`.

Один semaphore запрещает параллельные UI-операции; отдельный gate защищает updater и client updater. Play недоступен в update/apply. Cancellation разрешена до критического apply, затем transaction обязана закончить commit или rollback.

## Обновление клиента

```text
manifest + signature
  → RSA-PSS verify
  → schema/SemVer/path/URL validation
  → local size + SHA-256 diff
  → disk-space reservation
  → parallel streaming downloads to .part/staging
  → size + SHA-256 verification
  → backup + journal(Applying)
  → atomic move/delete
  → final verification
  → installed-version + managed-files + commit
```

При исключении stage меняется на `RollbackRequired`, originals восстанавливаются и повторно хешируются. При старте `RecoverAsync` откатывает `Applying/RollbackRequired` либо очищает не применённый staging.

## Microsoft и Minecraft

MSAL выполняет OAuth через системный browser. Token cache serializes внутри callback и передаётся `ITokenVault`; Windows implementation использует DPAPI CurrentUser. CmlLib выполняет Xbox/Minecraft Java chain и создаёт `MSession` только после успешного профиля/entitlement.

MinecraftLauncher устанавливает official version metadata/libraries/assets. FabricInstaller добавляет выбранный loader. `MLaunchOption` получает Cml session, RAM/window/Java и отдельные user JVM/game arguments. ProcessWrapper читает stdout/stderr; фильтр скрывает строки с маркерами токенов. Process gate запрещает второй запуск.

## MVVM и DI

Code-behind содержит только WPF lifecycle/closing. Команды находятся в ViewModels и созданы CommunityToolkit.Mvvm. Все внешние операции выражены интерфейсами Core и внедряются через `Microsoft.Extensions.DependencyInjection`. Disposable singletons освобождаются ServiceProvider при shutdown.
