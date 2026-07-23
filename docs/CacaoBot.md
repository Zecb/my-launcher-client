# CacaoBot

## Среда

- Minecraft 1.21.4
- Fabric Loader 0.16.14
- Fabric API 0.119.4+1.21.4
- Yarn mappings 1.21.4+build.8
- Java 21
- Встроенные библиотеки клиента: Brigadier, Gson и EventAPI

Модуль использует только клиентские тики, клавиши движения, `ClientPlayerInteractionManager`
и обычные экранные клики. Он не подделывает пакеты, не меняет скорость игры, не телепортирует
игрока и не пытается обходить AFK/античит или повторно подключаться после отключения.

## Структура

```text
vurst/visual/client/modules/impl/utility/CacaoBot.java
vurst/visual/client/modules/impl/utility/cacao/
  CacaoBotState.java
  CacaoSettings.java
  CacaoRegion.java
  CacaoProfileStore.java
  FarmHandler.java
  CocoaFarmHandler.java
  CocoaAgePolicy.java
  CocoaPlant.java
  IncrementalFarmScanner.java
  CacaoScanSnapshot.java
  RoutePlanner.java
  SafePathController.java
  InteractionUtil.java
  ToolController.java
  HarvestController.java
  DropCollector.java
  ReplantController.java
  StorageScanner.java
  StorageSelectionPolicy.java
  StorageController.java
  InventoryPolicy.java
  SafetyMonitor.java
  CacaoStatistics.java
  test/CacaoBotUnitTests.java
vurst/visual/base/comand/impl/CacaoBotCommand.java
```

`CacaoBot` — только оркестратор. `FarmHandler` является общей точкой расширения для других
культур. Сканер обрабатывает ограниченное число блоков в тик. A* имеет лимит узлов,
дистанции и высоты падения; путь не ломает/не ставит блоки и исключает огонь, лаву,
кактус и магму. Контроллер контейнера оставляет заданный резерв и перемещает только
какао-бобы из allow-list.

## Состояния

```text
IDLE -> VALIDATING -> SCANNING -> SELECTING_TARGET -> PATHFINDING
     -> MOVING_TO_CROP -> EQUIPPING_AXE -> BREAKING -> COLLECTING_DROPS
     -> EQUIPPING_COCOA -> REPLANTING

SEARCHING_CHEST -> PATHFINDING -> MOVING_TO_CHEST -> OPENING_CHEST
                -> DEPOSITING -> RETURNING -> SCANNING

SCANNING -> WAITING_FOR_GROWTH -> SCANNING
ошибка пути -> RECOVERING; внешний риск -> PAUSED; фатальная ошибка -> ERROR
```

## Команды

```text
.cacao-bot pos1
.cacao-bot pos2
.cacao-bot post1
.cacao-bot post2
.cacao-bot chest
.cacao-bot start
.cacao-bot stop
.cacao-bot pause
.cacao-bot resume
.cacao-bot status
.cacao-bot clear
.cacao-bot settings
```

`post1` и `post2` являются точными псевдонимами `pos1` и `pos2`. После задания обеих
точек модуль порционно выводит размеры, число чанков, хранилищ, джунглевых брёвен,
всех и зрелых растений. `.cacao-bot chest` принимает только хранилище, на которое
наведён прицел и которое входит в область.

Интерфейс настроек, значения режимов и вывод `.cacao-bot status/settings` переведены
на русский. Старые английские значения конфигурации автоматически преобразуются при
загрузке. Поиск опоры использует ванильный тег `minecraft:jungle_logs`, поэтому работают
обычные и очищенные джунглевые брёвна, а также блоки джунглевого дерева.

## Сборка и тесты

```bat
cd /d "C:\client\client vil"
set "JAVA_HOME=C:\Program Files\Java\jdk-21.0.11"
C:\Gradle\gradle-8.14.3\bin\gradle.bat clean build
C:\Gradle\gradle-8.14.3\bin\gradle.bat testCacaoBot
run_main.bat
```

Для локальной проверки создайте небольшую ферму в обычном мире, поставьте сундук
внутри выделяемого кубоида, положите в инвентарь исправный топор, минимум 64 какао-боба
и оставьте свободный слот. Задайте противоположные углы через `pos1`/`pos2`, наведитесь
на сундук и выполните `chest`, затем `start`.

Проверьте отдельно: незрелое растение не ломается; зрелое собирается и восстанавливается;
при полном сундуке работа ставится на паузу; при низкой прочности топора он заменяется
или бот ставится на паузу; последний резерв не выгружается; `stop` сразу освобождает
клавиши; урон, опасный моб и меню вызывают паузу согласно настройкам. Сервер для теста
должен быть локальным или приватным с явным разрешением на автоматизацию.

Файл клиента `current_config.vurstvisual` шифруется существующим ConfigManager. Поэтому
`cacao-bot.example.json` показывает полный расшифрованный раздел `Modules.CacaoBot`,
а редактировать рабочий файл вручную не требуется: настройки сохраняются клиентом.
