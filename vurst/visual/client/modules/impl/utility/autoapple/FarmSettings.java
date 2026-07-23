package vurst.visual.client.modules.impl.utility.autoapple;

import java.util.List;
import vurst.visual.client.modules.api.setting.Setting;
import vurst.visual.client.modules.api.setting.impl.BooleanSetting;
import vurst.visual.client.modules.api.setting.impl.ModeSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;
import vurst.visual.client.modules.api.setting.impl.StringSetting;

public final class FarmSettings {
    public static final String ANCHOR_LOOK = "Блок под прицелом";
    public static final String ANCHOR_PLAYER = "Позиция игрока";
    public static final String ANCHOR_POS1 = "Существующий pos1";
    public static final String ROTATION_NONE = "Нет";
    public static final String ROTATION_CLIENT = "Клиентский";
    public static final String ROTATION_MANAGER = "Существующий менеджер поворотов";
    public static final String CLEAN_OUTPUTS = "Только ресурсы фермы";
    public static final String CLEAN_STRICT = "Строгий белый список";

    public final ModeSetting anchorMode = new ModeSetting("Режим точки фермы", ANCHOR_LOOK, ANCHOR_PLAYER, ANCHOR_POS1);
    public final BooleanSetting autoStart = new BooleanSetting("Автозапуск", false);
    public final BooleanSetting resumeWhenSupplied = new BooleanSetting("Продолжать после пополнения", true);
    public final BooleanSetting serverSafeMode = new BooleanSetting("Безопасный режим сервера", true);
    public final ModeSetting notificationMode = new ModeSetting("Уведомления", "Важные", "Все", "Только ошибки", "Выкл.");

    public final NumberSetting placeDelay = new NumberSetting("Задержка установки", 200f, 150f, 1000f, 25f);
    public final NumberSetting placeRetryCount = new NumberSetting("Количество повторов установки", 3f, 1f, 8f, 1f);
    public final NumberSetting placeConfirmationTimeout = new NumberSetting("Тайм-аут подтверждения установки", 1500f, 500f, 5000f, 100f);
    public final NumberSetting maximumGrowthTime = new NumberSetting("Максимальное время роста", 12f, 3f, 60f, 1f);
    public final NumberSetting maximumBoneMealUses = new NumberSetting("Максимум применений костной муки", 16f, 1f, 64f, 1f);
    public final NumberSetting boneMealUseDelay = new NumberSetting("Задержка применения костной муки", 250f, 100f, 2000f, 50f);
    public final NumberSetting growthConfirmationTimeout = new NumberSetting("Тайм-аут подтверждения роста", 1500f, 500f, 5000f, 100f);

    public final NumberSetting horizontalScanRadius = new NumberSetting("Радиус поиска по горизонтали", 6f, 3f, 12f, 1f);
    public final NumberSetting verticalScanRadius = new NumberSetting("Радиус поиска по вертикали", 12f, 6f, 24f, 1f);
    public final NumberSetting maximumTreeBlocks = new NumberSetting("Максимум блоков дерева", 160f, 32f, 512f, 8f);
    public final BooleanSetting includeLargeOak = new BooleanSetting("Учитывать большие дубы", true);
    public final BooleanSetting debugRender = new BooleanSetting("Отладочная визуализация", false);
    public final NumberSetting maximumDistanceFromAnchor = new NumberSetting("Максимальная дистанция от точки", 8f, 4f, 16f, 0.5f);

    public final ModeSetting hoePriority = new ModeSetting("Приоритет мотыги", "Лучший Fortune", "Лучшая скорость", "Сначала золотая", "Сначала алмазная", "Сохранение прочности");
    public final BooleanSetting allowGoldenHoe = new BooleanSetting("Разрешить золотую мотыгу", true);
    public final BooleanSetting allowDiamondHoe = new BooleanSetting("Разрешить алмазную мотыгу", true);
    public final BooleanSetting allowNetheriteHoe = new BooleanSetting("Разрешить незеритовую мотыгу", false);
    public final BooleanSetting allowGoldenAxe = new BooleanSetting("Разрешить золотой топор", true);
    public final BooleanSetting allowDiamondAxe = new BooleanSetting("Разрешить алмазный топор", true);
    public final BooleanSetting allowNetheriteAxe = new BooleanSetting("Разрешить незеритовый топор", false);
    public final BooleanSetting preferFortune = new BooleanSetting("Предпочитать Fortune", true);
    public final BooleanSetting avoidSilkTouch = new BooleanSetting("Избегать Silk Touch", true);
    public final NumberSetting minimumToolDurability = new NumberSetting("Минимальная прочность инструмента", 10f, 1f, 100f, 1f);
    public final NumberSetting minimumAxeDurability = new NumberSetting("Минимальная прочность топора", 10f, 1f, 100f, 1f);
    public final BooleanSetting preserveExpensiveTools = new BooleanSetting("Беречь дорогие инструменты", true);

    public final BooleanSetting breakLeavesFirst = new BooleanSetting("Сначала ломать листву", true);
    public final BooleanSetting breakLogsTopDown = new BooleanSetting("Ломать ствол сверху вниз", true);
    public final BooleanSetting breakLogsNearestFirst = new BooleanSetting("Сначала ближайшие блоки ствола", false);
    public final ModeSetting rotationMode = new ModeSetting("Режим поворота", ROTATION_CLIENT, ROTATION_MANAGER, ROTATION_NONE);
    public final BooleanSetting rotateToBlock = new BooleanSetting("Поворачиваться к блоку", true);
    public final BooleanSetting swingHand = new BooleanSetting("Взмах рукой", true);
    public final NumberSetting actionTimeout = new NumberSetting("Тайм-аут действия", 5000f, 1000f, 15000f, 250f);
    public final NumberSetting maximumRetries = new NumberSetting("Максимум повторов", 3f, 1f, 8f, 1f);

    public final BooleanSetting collectDrops = new BooleanSetting("Подбирать выпавшие предметы", true);
    public final NumberSetting pickupRadius = new NumberSetting("Радиус подбора", 5f, 1f, 8f, 0.5f);
    public final NumberSetting collectionTime = new NumberSetting("Время подбора", 3f, 1f, 15f, 0.5f);
    public final BooleanSetting returnToAnchor = new BooleanSetting("Возвращаться к точке", true);
    public final BooleanSetting avoidHazards = new BooleanSetting("Избегать опасностей", true);

    public final ModeSetting inventoryCleanupMode = new ModeSetting("Режим очистки инвентаря", CLEAN_OUTPUTS, CLEAN_STRICT);
    public final BooleanSetting keepApples = new BooleanSetting("Сохранять яблоки", false);
    public final BooleanSetting dropApples = new BooleanSetting("Выбрасывать яблоки", true);
    public final BooleanSetting dropSticks = new BooleanSetting("Выбрасывать палки", true);
    public final BooleanSetting dropLogs = new BooleanSetting("Выбрасывать брёвна", true);
    public final BooleanSetting dropLeaves = new BooleanSetting("Выбрасывать листву", true);
    public final NumberSetting keepMinimumSaplings = new NumberSetting("Минимум саженцев", 1f, 1f, 64f, 1f);
    public final NumberSetting keepMinimumBoneMeal = new NumberSetting("Минимум костной муки", 0f, 0f, 2304f, 1f);
    public final StringSetting protectedHotbarSlots = new StringSetting("Защищённые слоты хотбара", "", 32);
    public final BooleanSetting protectNamedItems = new BooleanSetting("Защищать именные предметы", true);
    public final BooleanSetting protectOffhand = new BooleanSetting("Защищать вторую руку", true);
    public final BooleanSetting protectArmor = new BooleanSetting("Защищать броню", true);
    public final NumberSetting dropDelay = new NumberSetting("Задержка выбрасывания", 150f, 100f, 1000f, 25f);

    public final BooleanSetting renderAnchor = new BooleanSetting("Показывать точку фермы", true);
    public final BooleanSetting renderTreeBlocks = new BooleanSetting("Показывать блоки дерева", false);
    public final BooleanSetting renderCurrentTarget = new BooleanSetting("Показывать текущую цель", true);
    public final BooleanSetting renderBreakQueue = new BooleanSetting("Показывать очередь разрушения", false);
    public final BooleanSetting renderState = new BooleanSetting("Показывать состояние", true);
    public final BooleanSetting renderError = new BooleanSetting("Показывать ошибку", true);

    public List<Setting> all() {
        return List.of(autoStart, resumeWhenSupplied, serverSafeMode,
            placeDelay, maximumGrowthTime, maximumBoneMealUses, boneMealUseDelay,
            horizontalScanRadius, verticalScanRadius, maximumTreeBlocks,
            rotateToBlock, collectDrops, keepApples);
    }

    public int horizontalRadius() { return (int) horizontalScanRadius.getCurrent(); }
    public int verticalRadius() { return (int) verticalScanRadius.getCurrent(); }
    public int maximumBlocks() { return (int) maximumTreeBlocks.getCurrent(); }
    public int retries() { return (int) maximumRetries.getCurrent(); }
    public long actionTimeoutMs() { return (long) actionTimeout.getCurrent(); }
    public long placeTimeoutMs() { return (long) placeConfirmationTimeout.getCurrent(); }
    public long growthTimeoutMs() { return (long) growthConfirmationTimeout.getCurrent(); }
}
