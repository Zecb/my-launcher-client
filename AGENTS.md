# Правила работы с MyClient Launcher

- После каждого изменения C# или XAML выполнять `dotnet build -c Release` и `dotnet test -c Release`.
- Никогда не добавлять токены, пароли, OAuth-коды, private key или сертификаты в репозиторий.
- Не отключать проверку RSA-PSS подписи манифеста, TLS или проверку владения Minecraft.
- Не добавлять cracked/offline mode, подмену UUID или access token.
- Сохранять MVVM и DI; бизнес-логика не должна попадать в code-behind.
- Не блокировать UI thread; сетевые и файловые операции должны быть async и принимать `CancellationToken`.
- При изменении формата манифеста повышать `schemaVersion` и добавлять миграционные тесты.
- Для новой бизнес-логики добавлять unit-тесты, для обновления файлов — интеграционные тесты с временным каталогом.
- При изменении релизного процесса обновлять `README.md` и `docs/RELEASES.md`.
- Не удалять пользовательские `saves`, `screenshots`, `resourcepacks`, `shaderpacks`, `logs`, `servers.dat` и `options.txt`.
