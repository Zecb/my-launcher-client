# Клиентский манифест

## Формат schemaVersion 1

`manifest.json` — UTF-8 JSON со строгими именами и без неизвестных полей. Основные поля:

- `schemaVersion`: сейчас только `1`;
- `clientId`: идентификатор сборки;
- `version`: SemVer клиента;
- `channel`: `stable` или `beta`;
- `publishedAtUtc`: UTC timestamp;
- `minimumLauncherVersion`: минимальный SemVer лаунчера;
- `minecraftVersion`, `loader.type`, `loader.version`;
- `baseUrl`: абсолютный HTTPS base URL;
- `files`: управляемые файлы с `path`, relative/HTTPS `url`, `size`, lowercase SHA-256, `required`, `executable`;
- `removedFiles`: ранее управляемые файлы для удаления;
- `preservedPaths`: дополнительные glob-защиты;
- `managedDirectories`: каталоги, где Strict Modpack может искать extras.

Неизвестная схема, invalid SemVer/SHA, negative size, duplicate case-insensitive path, absolute/UNC/device path, пустой segment, `.`/`..`, wildcard в file path, insecure URL и пересечение removed/protected отклоняются до записи.

Release разрешает только HTTPS. Debug разрешает HTTP исключительно для loopback.

## Подпись

1. Генератор serializes окончательные bytes `manifest.json`.
2. SHA-256 подписывается RSA-PSS private key.
3. Raw signature сохраняется base64 UTF-8 в `manifest.sig`.
4. Лаунчер загружает оба ограниченными по размеру ответами и проверяет встроенным public key.
5. JSON разбирается только после успешной подписи.

Изменение whitespace после подписи делает signature invalid. Private key существует только локально/в CI secret; public key выпускается вместе с launcher. Ротация ключа требует релиза лаунчера с новым доверенным public key до публикации манифеста новым private key.

## Пути и preserved data

Всегда защищены `saves/**`, `screenshots/**`, `resourcepacks/**`, `shaderpacks/**`, `logs/**`, `servers.dat`, `options.txt`. `removedFiles` не может пересекать их. В Managed Files Only посторонние файлы вообще не перечисляются для удаления. Strict Modpack работает только внутри `managedDirectories` и всё равно применяет protected patterns.

`baseUrl` оканчивается `/`; relative `url` разрешается относительно него. Файлы Minecraft, libraries и assets не должны находиться в payload: CmlLib получает их из официальных источников.

## Генератор

См. команду в README. `--previous-manifest` вычисляет paths, которые были в предыдущем release и исчезли сейчас. Обязательные параметры: input, version, minimum launcher, Minecraft/loader versions и HTTPS base URL. Key передаётся через `--private-key` или `CLIENT_MANIFEST_PRIVATE_KEY` (PEM либо путь к secret file).

Любое несовместимое изменение требует `schemaVersion: 2`, обновления validator/generator и migration tests. Launcher schema 1 обязан отклонять неизвестную схему.

Для GitHub Releases добавьте `--url-mode github --assets-output artifacts/client-assets`. Генератор создаст плоские уникальные asset names и запишет их в `files[].url`, сохранив исходный destination в `files[].path`. Загружайте содержимое `assets-output` вместе с манифестом и подписью.
