# Безопасность

## Модель угроз

Учитываются подмена update server/DNS, повреждение CDN, malicious manifest, path traversal/UNC/device paths, symlink escape, partial/crashed apply, утечка OAuth tokens, логирование secrets, compromised CI key и подмена launcher binary.

Не защищаем от администратора/вредоносного ПО, уже полностью контролирующего Windows-профиль пользователя. Authenticode и least-privilege CI уменьшают, но не устраняют supply-chain risk.

## Update trust

- TLS certificate validation никогда не отключается.
- Release принимает только HTTPS; Debug HTTP ограничен loopback.
- Manifest проверяется RSA-PSS/SHA-256 встроенным public key до JSON parsing.
- Каждый payload имеет точный size и lowercase SHA-256.
- Unknown schema/min launcher/insecure path/URL приводит к hard stop; bypass-кнопки нет.
- Launcher self-update выполняет Velopack, приложение не заменяет свой запущенный EXE.
- Публичный release следует подписывать Authenticode certificate владельца.

## Filesystem

Paths должны быть relative, без `..`, drive colon, UNC, device prefix, empty segments и wildcard. После `Path.GetFullPath` destination обязан иметь client-root prefix. Каждый существующий segment проверяется на `FileAttributes.ReparsePoint`; symlink/junction запрещён. Staging и backup также используют безопасный resolver.

Transaction journal сохраняется до critical apply. Originals копируются в backup с hash. При сбое rollback возвращает originals, проверяет hash и удаляет новые файлы без originals. После crash следующий startup завершает rollback/cleanup до Play.

## Аккаунты

Launcher — public OAuth client без client secret. Системный browser обрабатывает пароль Microsoft. MSAL token cache шифруется Windows DPAPI CurrentUser. Access/refresh token, password, OAuth code и Authorization headers не выводятся в UI/logs и не передаются серверу проекта. Удаление аккаунта удаляет MSAL account/metadata; sign-out не создаёт offline session.

## CI secrets

- `CLIENT_MANIFEST_PRIVATE_KEY` — RSA private PEM, только client release environment;
- `WINDOWS_CERTIFICATE_BASE64` и `WINDOWS_CERTIFICATE_PASSWORD` — optional Authenticode;
- `MICROSOFT_CLIENT_ID` при желании внедряется как публичная release configuration, это не password.

GitHub environments должны требовать review, workflow permissions минимальны, Actions pin/update контролируются владельцем. Private key не печатается; temporary file удаляется runner teardown. Никогда не сохраняйте PFX/PEM как artifact.

## Журналирование и disclosure

Serilog хранит application/version/OS/stages/correlation IDs и exceptions. Игровой output с маркерами access/refresh/authorization редактируется. Диагностика показывает только факт Microsoft session. При обнаружении уязвимости не публикуйте private issue вместе с реальными tokens/keys; отзовите затронутый secret и свяжитесь через `SUPPORT_URL`.
