package vurst.visual.client.modules.impl.utility.test;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TestPriceParser {
    private static final Pattern NUMBER = Pattern.compile("(?iu)(?:[$₽]\\s*)?(\\d[\\d\\s,._]*)(?:\\s*([kкmм]))?");
    private TestPriceParser() {}

    public static OptionalLong parse(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return OptionalLong.empty();
        List<String> lines = new ArrayList<>();
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore != null) for (Text line : lore.lines()) lines.add(TestItemMatcher.clean(line.getString()));
        lines.add(TestItemMatcher.clean(stack.getName().getString()));
        for (String line : lines) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.contains("цена") || lower.contains("price") || lower.contains("стоим") || lower.contains("$") || lower.contains("₽")) {
                OptionalLong parsed = parseLine(line);
                if (parsed.isPresent()) return parsed;
            }
        }
        for (String line : lines) {
            OptionalLong parsed = parseLine(line);
            if (parsed.isPresent()) return parsed;
        }
        return OptionalLong.empty();
    }

    static OptionalLong parseLine(String line) {
        if (line == null || line.isBlank()) return OptionalLong.empty();
        Matcher matcher = NUMBER.matcher(line);
        while (matcher.find()) {
            String digits = matcher.group(1).replaceAll("[\\s,._]", "");
            try {
                long value = Long.parseLong(digits);
                String suffix = matcher.group(2);
                if (suffix != null && (suffix.equalsIgnoreCase("k") || suffix.equalsIgnoreCase("к"))) value = Math.multiplyExact(value, 1_000L);
                if (suffix != null && (suffix.equalsIgnoreCase("m") || suffix.equalsIgnoreCase("м"))) value = Math.multiplyExact(value, 1_000_000L);
                if (value > 0L) return OptionalLong.of(value);
            } catch (ArithmeticException ignored) { return OptionalLong.empty(); }
        }
        return OptionalLong.empty();
    }
}
