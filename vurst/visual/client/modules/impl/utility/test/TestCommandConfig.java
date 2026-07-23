package vurst.visual.client.modules.impl.utility.test;

import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TestCommandConfig {
    private static final Map<String, String> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("SELL_COMMAND", "/ah sell gui {price}");
        DEFAULTS.put("AUCTION_COMMAND", "/ah");
        DEFAULTS.put("WOOD_SEARCH_COMMAND", "/ah search дерево");
        DEFAULTS.put("SHOP_COMMAND", "/shop");
    }

    private final Path path;
    private final Map<String, String> values = new LinkedHashMap<>(DEFAULTS);

    public TestCommandConfig() {
        path = FabricLoader.getInstance().getGameDir().resolve("Test-commands.txt");
    }

    public void load() {
        values.clear();
        values.putAll(DEFAULTS);
        if (!Files.isRegularFile(path)) {
            writeTemplate();
            return;
        }
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int separator = line.indexOf('=');
                if (separator <= 0) continue;
                String key = line.substring(0, separator).trim().toUpperCase();
                String command = line.substring(separator + 1).trim();
                if (DEFAULTS.containsKey(key) && isValid(command)) values.put(key, command);
            }
        } catch (IOException ignored) {
            values.clear();
            values.putAll(DEFAULTS);
        }
    }

    private void writeTemplate() {
        List<String> lines = List.of(
                "# Команды модуля Test. Изменяйте только текст после знака =",
                "# Все команды должны начинаться со знака /",
                "# {price} заменяется точной ценой из настроек модуля",
                "SELL_COMMAND=/ah sell gui {price}",
                "AUCTION_COMMAND=/ah",
                "WOOD_SEARCH_COMMAND=/ah search дерево",
                "SHOP_COMMAND=/shop"
        );
        try {
            Files.createDirectories(path.getParent());
            Files.write(path, lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private boolean isValid(String command) {
        return command.startsWith("/") && command.length() > 1 && command.length() <= 256;
    }

    public String sell(long price) {
        String exactPrice = Long.toString(Math.max(1L, price));
        String command = values.get("SELL_COMMAND");
        if (command.contains("{price}")) return command.replace("{price}", exactPrice);
        String withoutLegacyPrice = command.replaceFirst("(?i)\\s+\\d+(?:[.,]\\d+)?[kKmMкКмМ]?\\s*$", "");
        return withoutLegacyPrice + " " + exactPrice;
    }
    public String auction() { return values.get("AUCTION_COMMAND"); }
    public String woodSearch() { return values.get("WOOD_SEARCH_COMMAND"); }
    public String shop() { return values.get("SHOP_COMMAND"); }
    public Path path() { return path; }
}
