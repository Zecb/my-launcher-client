# Релизы

## Версионирование и каналы

Launcher и client используют независимый SemVer `MAJOR.MINOR.PATCH`. Beta имеет prerelease, например `1.2.0-beta.1`. Stable никогда не выбирает prerelease; beta opt-in разрешает stable и beta candidates. Downgrade Velopack выключен.

Tags:

- `launcher-v1.2.0` → workflow лаунчера;
- `client-v1.2.0` → workflow клиентских файлов.

Tag должен точно соответствовать SemVer. Workflow проверяет отсутствие существующего GitHub Release и не перезаписывает assets.

## Launcher release

`release-launcher.yml` выполняет restore, format check, Release build/tests, self-contained `win-x64` publish, optional Authenticode, установку pinned stable Velopack CLI и `vpk pack`. Сначала создаётся draft release, все setup/full/delta/feed assets загружаются, затем release публикуется. Ошибка любого шага оставляет draft и не объявляет release готовым.

Stable tag использует channel `stable`; prerelease tag должен явно соответствовать beta release policy и channel. Update URL указывает на feed/source, поддерживаемый Velopack.

## Client release

`release-client.yml` берёт содержимое `client-payload/`. Если репозиторий содержит Gradle wrapper, workflow может собрать существующий Fabric client и скопировать разрешённый artifact. ManifestGenerator получает private key через temporary secret file, формирует hashes, removed list и signature. Release не создаётся без успешной подписи.

Перед первым запуском замените placeholders owner/repository/base URL и определите, какие artifacts законно распространять.

## Rollback и срочный релиз

Client update откатывается локально автоматически при apply/final verification failure. Для глобального rollback выпустите новую, более высокую SemVer с содержимым предыдущей исправной сборки; не делайте downgrade. Для critical launcher update увеличьте version, выпустите fixed launcher и поднимите `minimumLauncherVersion` следующего client manifest. UI блокирует несовместимый manifest.

Удаление уже опубликованного release/feed опасно: установленные клиенты могут получать 404. Исправляйте новым tag. Private key compromise требует отзыва CI secret, новой RSA-пары, launcher release с новым public key и только затем client release.
