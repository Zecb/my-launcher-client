package vurst.visual.client.modules.impl.utility.cacao;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import vurst.visual.client.modules.api.setting.Setting;
import vurst.visual.client.modules.api.setting.impl.BooleanSetting;
import vurst.visual.client.modules.api.setting.impl.ItemSelectSetting;
import vurst.visual.client.modules.api.setting.impl.ModeSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;

public final class CacaoSettings {
    public static final String TOOL_BEST = "Лучший топор";
    public static final String TOOL_ANY = "Любой топор";
    public static final String TOOL_SELECTED = "Выбранный слот";
    public static final String TOOL_HAND = "В руке";
    public static final String REPLANT_RESTORE = "Только восстановление";
    public static final String REPLANT_FILL = "Заполнять свободные стороны";
    public static final String ROUTE_SERPENTINE = "Змейка";
    public static final String ROUTE_NEAREST = "Ближайший";
    public static final String ROUTE_ROWS = "По рядам";
    public static final String ROUTE_CACHED = "Кэшированный";

    public final ModeSetting toolMode = new ModeSetting("Режим топора", TOOL_BEST, TOOL_ANY, TOOL_SELECTED, TOOL_HAND);
    public final NumberSetting minimumDurability = new NumberSetting("Минимальная прочность", 20f, 1f, 500f, 1f);
    public final NumberSetting pickupRadius = new NumberSetting("Радиус подбора", 5f, 1f, 12f, 0.5f);
    public final NumberSetting pickupTimeout = new NumberSetting("Тайм-аут подбора", 5f, 1f, 30f, 0.5f);
    public final ModeSetting replantMode = new ModeSetting("Режим посадки", REPLANT_RESTORE, REPLANT_FILL);
    public final NumberSetting reservedCocoaBeans = new NumberSetting("Резерв какао-бобов", 64f, 1f, 320f, 1f);
    public final NumberSetting depositThreshold = new NumberSetting("Порог выгрузки", 128f, 1f, 1728f, 1f);
    public final NumberSetting freeSlotsThreshold = new NumberSetting("Минимум свободных слотов", 3f, 1f, 12f, 1f);
    public final NumberSetting rescanInterval = new NumberSetting("Интервал сканирования", 5f, 1f, 60f, 1f);
    public final NumberSetting growthCheckInterval = new NumberSetting("Интервал проверки роста", 30f, 5f, 300f, 5f);
    public final NumberSetting scanBlocksPerTick = new NumberSetting("Блоков сканирования за тик", 384f, 32f, 2048f, 32f);
    public final ModeSetting routeMode = new ModeSetting("Режим маршрута", ROUTE_SERPENTINE, ROUTE_NEAREST, ROUTE_ROWS, ROUTE_CACHED);
    public final NumberSetting maxPathDistance = new NumberSetting("Максимальная длина пути", 96f, 8f, 256f, 1f);
    public final NumberSetting maxFallHeight = new NumberSetting("Максимальная высота падения", 3f, 1f, 6f, 1f);
    public final NumberSetting stuckTimeout = new NumberSetting("Тайм-аут застревания", 3f, 1f, 15f, 0.5f);
    public final NumberSetting pathRetryCount = new NumberSetting("Повторов маршрута", 3f, 1f, 8f, 1f);
    public final BooleanSetting allowBarrels = new BooleanSetting("Разрешить бочки", true);
    public final BooleanSetting allowShulkerBoxes = new BooleanSetting("Разрешить шалкеры", false);
    public final BooleanSetting pauseOnDamage = new BooleanSetting("Пауза при уроне", true);
    public final BooleanSetting pauseOnPlayerNearby = new BooleanSetting("Пауза при игроке рядом", false);
    public final BooleanSetting pauseOnHostileMob = new BooleanSetting("Пауза при опасном мобе", true);
    public final BooleanSetting pauseOnInventoryScreen = new BooleanSetting("Пауза в инвентаре", true);
    public final BooleanSetting pauseOnChat = new BooleanSetting("Пауза в чате", true);
    public final BooleanSetting pauseOnDisconnect = new BooleanSetting("Пауза при отключении", true);
    public final NumberSetting safetyRadius = new NumberSetting("Радиус безопасности", 8f, 2f, 24f, 0.5f);
    public final ItemSelectSetting depositAllowList = new ItemSelectSetting("Предметы для выгрузки", new ArrayList<>(List.of("cocoa_beans")));

    public List<Setting> all() {
        return List.of(toolMode, minimumDurability, pickupRadius, pickupTimeout, replantMode,
            reservedCocoaBeans, depositThreshold, freeSlotsThreshold, rescanInterval,
            growthCheckInterval, scanBlocksPerTick, routeMode, maxPathDistance, maxFallHeight,
            stuckTimeout, pathRetryCount, allowBarrels, allowShulkerBoxes, pauseOnDamage,
            pauseOnPlayerNearby, pauseOnHostileMob, pauseOnInventoryScreen, pauseOnChat,
            pauseOnDisconnect, safetyRadius, depositAllowList);
    }

    public int minimumDurability() { return Math.max(1, (int) minimumDurability.getCurrent()); }
    public int reserve() { return Math.max(1, (int) reservedCocoaBeans.getCurrent()); }
    public int freeSlotsThreshold() { return Math.max(1, (int) freeSlotsThreshold.getCurrent()); }
    public int retries() { return Math.max(1, (int) pathRetryCount.getCurrent()); }
    public long pickupTimeoutMs() { return (long) (pickupTimeout.getCurrent() * 1000f); }
    public long rescanIntervalMs() { return (long) (rescanInterval.getCurrent() * 1000f); }
    public long growthCheckIntervalMs() { return (long) (growthCheckInterval.getCurrent() * 1000f); }
    public long stuckTimeoutMs() { return (long) (stuckTimeout.getCurrent() * 1000f); }

    /** Keeps existing English CacaoBot configs usable after translating the UI. */
    public void migrateLegacy(JsonObject moduleObject) {
        if (moduleObject == null || !moduleObject.has("Settings")) return;
        JsonObject values = moduleObject.getAsJsonObject("Settings");
        alias(values, "ToolMode", "Режим топора");
        alias(values, "MinimumDurability", "Минимальная прочность");
        alias(values, "PickupRadius", "Радиус подбора");
        alias(values, "PickupTimeout", "Тайм-аут подбора");
        alias(values, "ReplantMode", "Режим посадки");
        alias(values, "ReservedCocoaBeans", "Резерв какао-бобов");
        alias(values, "DepositThreshold", "Порог выгрузки");
        alias(values, "FreeSlotsThreshold", "Минимум свободных слотов");
        alias(values, "RescanInterval", "Интервал сканирования");
        alias(values, "GrowthCheckInterval", "Интервал проверки роста");
        alias(values, "ScanBlocksPerTick", "Блоков сканирования за тик");
        alias(values, "RouteMode", "Режим маршрута");
        alias(values, "MaxPathDistance", "Максимальная длина пути");
        alias(values, "MaxFallHeight", "Максимальная высота падения");
        alias(values, "StuckTimeout", "Тайм-аут застревания");
        alias(values, "PathRetryCount", "Повторов маршрута");
        alias(values, "AllowBarrels", "Разрешить бочки");
        alias(values, "AllowShulkerBoxes", "Разрешить шалкеры");
        alias(values, "PauseOnDamage", "Пауза при уроне");
        alias(values, "PauseOnPlayerNearby", "Пауза при игроке рядом");
        alias(values, "PauseOnHostileMob", "Пауза при опасном мобе");
        alias(values, "PauseOnInventoryScreen", "Пауза в инвентаре");
        alias(values, "PauseOnChat", "Пауза в чате");
        alias(values, "PauseOnDisconnect", "Пауза при отключении");
        alias(values, "SafetyRadius", "Радиус безопасности");
        alias(values, "DepositAllowList", "Предметы для выгрузки");
        translateMode(values, "Режим топора", "BestAxe", TOOL_BEST, "AnyAxe", TOOL_ANY,
            "SelectedSlot", TOOL_SELECTED, "Hand", TOOL_HAND);
        translateMode(values, "Режим посадки", "RestoreOnly", REPLANT_RESTORE,
            "FillEmptySides", REPLANT_FILL);
        translateMode(values, "Режим маршрута", "Serpentine", ROUTE_SERPENTINE,
            "Nearest", ROUTE_NEAREST, "Rows", ROUTE_ROWS, "Cached", ROUTE_CACHED);
    }

    private static void alias(JsonObject values, String oldName, String newName) {
        if (!values.has(newName) && values.has(oldName)) values.add(newName, values.get(oldName).deepCopy());
    }

    private static void translateMode(JsonObject values, String setting, String... replacements) {
        JsonElement element = values.get(setting);
        if (element == null || !element.isJsonPrimitive()) return;
        String current = element.getAsString();
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            if (current.equals(replacements[i])) { values.addProperty(setting, replacements[i + 1]); return; }
        }
    }
}
